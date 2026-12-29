package keiyoushi.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import eu.kanade.tachiyomi.source.online.HttpSource
import keiyoushi.source.model.Page
import keiyoushi.utils.applicationContext
import keiyoushi.utils.md5
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.AsyncTimeout
import okio.Buffer
import java.io.File
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours

/**
 * Reads chapters that are PDF files, drawing their pages as JPEG images.
 *
 * A file is downloaded once to the app's cache, and stays there until an hour after its last use. Mihon keeps the page
 * list of a chapter longer, so a file that is gone when the chapter is opened again is downloaded again. Requests for
 * the pages are never sent: added to the client as an interceptor, the reader answers them.
 *
 * ```kotlin
 * private val pdfReader = PdfReader(this) { url -> client.get(url, Fetch.XHR, NO_STORE) }
 *
 * override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(pdfReader)
 *
 * override suspend fun getPageList(chapter: SChapter): List<Page> = pdfReader.getPageList(chapter.url.toHttpUrl())
 * ```
 *
 * @param source the source the chapters are from, whose folder in the app's cache keeps the files.
 * @param maxWidth the widest a page is drawn, in pixels.
 * @param maxScale how much a page can be enlarged from its size in the file, given for 72 DPI.
 * @param download requests a file, with `CacheControl.Builder().noStore()` to keep it out of the client's own cache.
 */
class PdfReader(
    source: HttpSource,
    private val maxWidth: Float = 1500f,
    private val maxScale: Float = 2.5f,
    private val download: suspend (url: HttpUrl) -> Response,
) : Interceptor {

    // A subfolder: KeiSource keeps the filters in the source's folder, and downloadTo deletes the old files of this one
    private val cache by lazy { applicationContext.cacheDir.resolve("source_${source.id}/pdf") }

    private val downloadLock = Mutex()

    /** Returns the pages of the PDF at [url]. */
    suspend fun getPageList(url: HttpUrl): List<Page> {
        val pageCount = getFile(url).openPdf { it.pageCount }
        val pageUrl = HttpUrl.Builder().scheme("https").host(HOST).addQueryParameter(FILE, url.toString())
        return List(pageCount) { Page(it, imageUrl = pageUrl.fragment(it.toString()).build().toString()) }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != HOST) return chain.proceed(request)

        // The app gives a call two minutes, which a big file can outlast on a slow connection: the page's call stops counting
        // here, and the download keeps the limits of its own client
        (chain.call().timeout() as? AsyncTimeout)?.exit()

        val index = request.url.fragment!!.toInt()
        val file = runBlocking { getFile(request.url.queryParameter(FILE)!!.toHttpUrl()) }
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(file.openPdf { it.drawPage(index) }.asResponseBody(JPEG))
            .build()
    }

    private suspend fun getFile(url: HttpUrl): File {
        val file = cachedFile(url)
        if (!file.exists()) {
            downloadLock.withLock {
                if (!file.exists()) downloadTo(file, url)
            }
        }
        file.markUsed()
        return file
    }

    private suspend fun downloadTo(file: File, url: HttpUrl) {
        val expired = (Clock.System.now() - LIFETIME).toEpochMilliseconds()
        cache.listFiles()?.filter { it.lastModified() < expired }?.forEach { it.delete() }
        // The system can empty the app's cache at any time, folders included
        cache.mkdirs()

        val part = File(cache, "${file.name}.part")
        download(url).use { response ->
            part.outputStream().use { output -> response.body.byteStream().copyTo(output) }
        }
        // Fails on anything but a PDF, such as an error page, which would be read again for an hour if it was kept
        part.openPdf { it.pageCount }
        part.renameTo(file)
    }

    private fun cachedFile(url: HttpUrl) = File(cache, "${url.toString().md5().toHexString()}.pdf")

    private fun File.markUsed() = setLastModified(Clock.System.now().toEpochMilliseconds())

    private fun <T> File.openPdf(block: (PdfRenderer) -> T): T = ParcelFileDescriptor.open(this, ParcelFileDescriptor.MODE_READ_ONLY)
        .use { descriptor -> PdfRenderer(descriptor).use(block) }

    private fun PdfRenderer.drawPage(index: Int): Buffer = openPage(index).use { page ->
        val scale = minOf(maxScale, maxWidth / page.width)
        val bitmap = Bitmap.createBitmap((page.width * scale).toInt(), (page.height * scale).toInt(), Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        val image = Buffer()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, image.outputStream())
        bitmap.recycle()
        image
    }

    private companion object {
        // Not the host of the file: the client sends five requests at a time to a host, and pages waiting for the file
        // would hold back its download
        const val HOST = "keiyoushi-pdf"
        const val FILE = "file"
        val LIFETIME = 1.hours
        val JPEG = "image/jpeg".toMediaType()
    }
}
