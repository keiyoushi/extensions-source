package eu.kanade.tachiyomi.extension.all.nbtindia

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.applicationContext
import keiyoushi.utils.asJsoup
import keiyoushi.utils.md5
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.AsyncTimeout
import okio.Buffer
import java.io.File
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours

@Source
abstract class NbtIndia : KeiSource() {

    override val supportsLatest = false

    private val pdfCache by lazy {
        File(applicationContext.cacheDir, "source_$id/pdf")
    }
    private val downloadLock = Mutex()

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)
        .addInterceptor(::renderPdfPage)

    override fun getHomeUrl(): String = "$baseUrl/e-books/"

    private suspend fun fetchAllBooks(): List<SManga> {
        val doc = client.get("$baseUrl/e-books/", headers, Fetch.DOCUMENT).asJsoup()
        return doc.select(".bootom-wrap").mapNotNull { card ->
            val link = card.selectFirst("a[href]")?.attr("href")?.takeIf(String::isNotBlank)
                ?: return@mapNotNull null
            val title = card.selectFirst("h4")?.text()?.takeIf(String::isNotBlank)
                ?: return@mapNotNull null
            val cover = card.selectFirst("img")?.attr("src")?.takeIf(String::isNotBlank)
                ?.let { "$baseUrl/e-books/${it.trimStart('/')}" }

            SManga(
                url = "/e-books/${link.trimStart('/')}",
                title = title,
                author = "National Book Trust, India",
                genres = listOf("Children", "Bilingual"),
                status = SManga.Status.COMPLETED,
                thumbnailUrl = cover,
            )
        }
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(
        mangas = fetchAllBooks(),
        hasNextPage = false,
    )

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val trimmed = query.trim()
        val books = fetchAllBooks().filter { book ->
            trimmed.isEmpty() || book.title.contains(trimmed, ignoreCase = true)
        }
        return MangasPage(mangas = books, hasNextPage = false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val path = url.encodedPath
        if (!path.startsWith("/e-books/web/") || !path.endsWith(".html")) return null
        val name = path.substringAfterLast('/').removeSuffix(".html").replace('_', ' ')
        return SManga(url = path, title = name)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            SManga(
                url = manga.url,
                title = manga.title,
                author = "National Book Trust, India",
                description = "Free bilingual illustrated e-book published by National Book Trust, India.",
                genres = listOf("Children", "Bilingual"),
                status = SManga.Status.COMPLETED,
                thumbnailUrl = manga.thumbnailUrl,
            )
        },
        chapters = {
            listOf(
                SChapter(
                    url = manga.url,
                    name = "Read E-book",
                    number = 1.0,
                ),
            )
        },
    )

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val readerUrl = "$baseUrl${chapter.url}"
        val html = client.get(readerUrl, headers, Fetch.DOCUMENT).body.string()
        val jsFile = VIEWER_JS_REGEX.findAll(html)
            .map { it.groupValues[1] }
            .firstOrNull { it != "pdf.js" && it != "viewer.js" }
            ?: return emptyList()

        val jsUrl = "$baseUrl/e-books/web/${jsFile.trimStart('/')}"
        val js = client.get(jsUrl, headers, Fetch.XHR).body.string()
        val pdfFile = DEFAULT_URL_REGEX.find(js)?.groupValues?.get(1) ?: return emptyList()
        val pdfUrl = "$baseUrl/e-books/web/${pdfFile.trimStart('/')}".toHttpUrl()

        val pageCount = getFile(pdfUrl).openPdf { it.pageCount }
        val pageUrl = HttpUrl.Builder()
            .scheme("https")
            .host(PDF_HOST)
            .addQueryParameter(FILE_PARAM, pdfUrl.toString())

        return List(pageCount) { index ->
            Page(index = index, imageUrl = pageUrl.fragment(index.toString()).build().toString())
        }
    }

    private suspend fun getFile(url: HttpUrl): File {
        val file = cachedFile(url)
        if (!file.exists()) {
            downloadLock.withLock {
                if (!file.exists()) downloadTo(file, url)
            }
        }
        file.setLastModified(Clock.System.now().toEpochMilliseconds())
        return file
    }

    private suspend fun downloadTo(file: File, url: HttpUrl) {
        val expired = (Clock.System.now() - PDF_LIFETIME).toEpochMilliseconds()
        pdfCache.listFiles()?.filter { it.lastModified() < expired }?.forEach(File::delete)
        pdfCache.mkdirs()

        val part = File(pdfCache, "${file.name}.part")
        val response = client.get(url, headers, Fetch.XHR, NO_STORE)
        response.use { resp ->
            if (!resp.isSuccessful) throw HttpException(resp.code)
            part.outputStream().use { output -> resp.body.byteStream().copyTo(output) }
        }
        part.openPdf { it.pageCount }
        part.renameTo(file)
    }

    private fun renderPdfPage(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != PDF_HOST) return chain.proceed(request)

        (chain.call().timeout() as? AsyncTimeout)?.exit()

        val index = request.url.fragment!!.toInt()
        val pdfUrl = request.url.queryParameter(FILE_PARAM)!!.toHttpUrl()
        val file = runBlocking { getFile(pdfUrl) }

        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(file.openPdf { it.drawPage(index) }.asResponseBody(JPEG))
            .build()
    }

    private fun cachedFile(url: HttpUrl): File = File(pdfCache, "${url.toString().md5().toHexString()}.pdf")

    private fun <T> File.openPdf(block: (PdfRenderer) -> T): T = ParcelFileDescriptor.open(this, ParcelFileDescriptor.MODE_READ_ONLY)
        .use { descriptor -> PdfRenderer(descriptor).use(block) }

    private fun PdfRenderer.drawPage(index: Int): Buffer = openPage(index).use { page ->
        val scale = minOf(MAX_SCALE, MAX_WIDTH / page.width)
        val bitmap = Bitmap.createBitmap(
            (page.width * scale).toInt().coerceAtLeast(1),
            (page.height * scale).toInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        bitmap.eraseColor(Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        val image = Buffer()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, image.outputStream())
        bitmap.recycle()
        image
    }

    companion object {
        private const val PDF_HOST = "keiyoushi-pdf"
        private const val FILE_PARAM = "file"
        private const val MAX_WIDTH = 1500f
        private const val MAX_SCALE = 2.5f
        private val PDF_LIFETIME = 1.hours
        private val NO_STORE = CacheControl.Builder().noStore().build()
        private val JPEG = "image/jpeg".toMediaType()
        private val VIEWER_JS_REGEX = Regex("""<script\s+src="([^"]+\.js)"""")
        private val DEFAULT_URL_REGEX = Regex("""defaultUrl:\s*\{\s*value:\s*"([^"]+\.pdf)"""")
    }
}
