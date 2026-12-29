package eu.kanade.tachiyomi.extension.pt.mangalivre

import eu.kanade.tachiyomi.network.HttpException
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.model.Page
import keiyoushi.utils.applicationContext
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.buffer
import okio.sink
import okio.source
import java.io.File
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

// Stores the open chapter's pages
internal class ReaderInterceptor(
    private val getBaseUrl: () -> String,
    private val getClient: () -> OkHttpClient,
    private val getHeaders: () -> Headers,
) : Interceptor {
    private val client get() = getClient()
    private val headers get() = getHeaders()
    private val apiUrl get() = "${getBaseUrl()}/api".toHttpUrl()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    @Volatile
    private var download: Download? = null

    @Volatile
    private var failure: Failure? = null
    private var checkRequired = false

    private val cacheDir get() = File(applicationContext.cacheDir, "toonlivre_pages")

    suspend fun getPageList(chapterUrl: String, reference: ChapterReferenceDto): List<Page> {
        val pageCount = lock.withLock {
            val access = openChapter(chapterUrl, reference, 1)
            access.chapter.pages?.let { pages -> return pages.mapIndexed { index, url -> Page(index, imageUrl = url) } }
            startDownload(chapterUrl, reference.chapterId, access, 1)
            access.chapter.pageCount
        }
        val pageUrl = chapterUrl.toHttpUrl().newBuilder()
            .host(PAGE_HOST)
            .addQueryParameter("manga", reference.mangaId)
            .addQueryParameter("chapter", reference.chapterId)
            .build()
        return List(pageCount) { Page(it, imageUrl = pageUrl.newBuilder().addQueryParameter("page", "${it + 1}").build().toString()) }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != PAGE_HOST) return chain.proceed(request)
        val file = try {
            runBlocking { page(request.url) }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException(e.message, e)
        }
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(file.source().buffer().asResponseBody(contentLength = file.length()))
            .build()
    }

    private suspend fun page(url: HttpUrl): File {
        val chapterId = url.queryParameter("chapter")!!
        val number = url.queryParameter("page")!!.toInt()
        val file = pageFile(chapterId, number)
        awaitDownload(chapterId, file)
        if (file.exists()) return file

        lock.withLock {
            awaitDownload(chapterId, file)
            if (!file.exists()) {
                // A failure holds for the chapter's other pages for a while instead of asking again for each
                failure?.takeIf { it.chapterId == chapterId && it.at.elapsedNow() < 10.seconds }?.let { throw it.error }
                val chapterUrl = url.newBuilder().host(getBaseUrl().toHttpUrl().host).query(null).build().toString()
                // The app's downloader asks for a few pages at once, in any order
                val startPage = ((number - PARALLEL_PAGES + 1).coerceAtLeast(1)..number).first { !pageFile(chapterId, it).exists() }
                val access = openChapter(chapterUrl, ChapterReferenceDto(url.queryParameter("manga")!!, chapterId), startPage)
                startDownload(chapterUrl, chapterId, access, startPage)
                awaitDownload(chapterId, file)
            }
            if (!file.exists()) {
                val error = IOException("Falha ao carregar a página, tente novamente")
                failure = Failure(chapterId, TimeSource.Monotonic.markNow(), error)
                throw error
            }
        }
        return file
    }

    private suspend fun awaitDownload(chapterId: String, file: File) {
        val current = download?.takeIf { it.chapterId == chapterId } ?: return
        while (!file.exists() && current.job.isActive) delay(100.milliseconds)
    }

    private suspend fun openChapter(chapterUrl: String, reference: ChapterReferenceDto, startPage: Int): ReaderAccessDto {
        download?.job?.join()
        return try {
            requestAccess(chapterUrl, reference, startPage)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = Failure(reference.chapterId, TimeSource.Monotonic.markNow(), e)
            throw e
        }
    }

    private fun startDownload(chapterUrl: String, chapterId: String, access: ReaderAccessDto, startPage: Int) {
        cacheDir.listFiles().orEmpty()
            .filter { it.name != chapterId }
            .sortedByDescending { it.lastModified() }
            .drop(KEPT_CHAPTERS)
            .forEach { it.deleteRecursively() }
        // async keeps a failure in the job
        val job = scope.async {
            val pages = access.chapter.pages
            if (pages != null) storeImages(chapterId, pages, startPage) else storePages(chapterUrl, chapterId, access.firstHandle!!)
        }
        download = Download(chapterId, job)
    }

    private suspend fun requestAccess(chapterUrl: String, reference: ChapterReferenceDto, startPage: Int): ReaderAccessDto {
        val loggedIn = refreshSession()
        if (loggedIn || !checkRequired) {
            postAccess(chapterUrl, reference, startPage, null)?.let { return it }
            checkRequired = true
        }
        val token = getTurnstileToken(chapterUrl, TURNSTILE_SITE_KEY, action = TURNSTILE_ACTION)
        repeat(2) { postAccess(chapterUrl, reference, startPage, token)?.let { return it } }
        throw IOException("Verificação de segurança falhou, tente novamente")
    }

    private suspend fun postAccess(chapterUrl: String, reference: ChapterReferenceDto, startPage: Int, token: String?): ReaderAccessDto? {
        val url = apiUrl.newBuilder().addPathSegments("reader/chapter/access").build()
        val body = ReaderAccessRequestDto(reference.mangaId, reference.chapterId, token, startPage.takeIf { it > 1 }).toJsonRequestBody()
        client.post(url, headers, Fetch.XHR.from(chapterUrl), body, ensureSuccess = false).use { response ->
            if (response.isSuccessful) return response.parseAs()
            if (response.body.contentType()?.subtype != "json") throw HttpException(response.code)
            val error = response.parseAs<ReaderAccessErrorDto>()
            if (!error.requiresTurnstile) throw IOException(error.error)
            return null
        }
    }

    private suspend fun refreshSession(): Boolean {
        val url = apiUrl.newBuilder().addPathSegments("auth/refresh").build()
        val cookies = client.cookieJar.loadForRequest(url).map { it.name }
        if ("access_token" in cookies) return true
        if ("refresh_token" !in cookies) return false
        return client.post(url, headers, Fetch.XHR, RequestBody.EMPTY, ensureSuccess = false).use { it.isSuccessful }
    }

    private suspend fun storeImages(chapterId: String, pages: List<String>, startPage: Int) = supervisorScope {
        val slots = Semaphore(PARALLEL_IMAGES)
        for (number in startPage..pages.size) {
            val file = pageFile(chapterId, number)
            if (file.exists()) continue
            slots.acquire()
            storeImageAsync(pages[number - 1], file, slots)
        }
    }

    private suspend fun storePages(chapterUrl: String, chapterId: String, firstHandle: ReaderHandleDto) = supervisorScope {
        val slots = Semaphore(PARALLEL_IMAGES)
        var handle: ReaderHandleDto? = firstHandle
        while (handle != null) {
            slots.acquire()
            val file = pageFile(chapterId, handle.pageNumber)
            val url = apiUrl.newBuilder().addPathSegment(handle.token).build()
            val page = retry { client.get(url, headers, Fetch.XHR.from(chapterUrl)).parseAs<ReaderPageDto>() }
            storeImageAsync(page.imageUrl, file, slots)
            handle = page.nextHandle
        }
    }

    private fun CoroutineScope.storeImageAsync(imageUrl: String, file: File, slots: Semaphore) = async {
        try {
            retry { storeImage(imageUrl, file) }
        } finally {
            slots.release()
        }
    }

    private suspend fun storeImage(imageUrl: String, file: File) {
        file.parentFile!!.mkdirs()
        val part = File("${file.path}.part")
        client.get(imageUrl, headers, Fetch.XHR).use { response ->
            if (response.body.contentType()?.type != "image") throw IOException("Not an image")
            part.sink().buffer().use { it.writeAll(response.body.source()) }
        }
        part.renameTo(file)
    }

    private suspend fun <T> retry(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        block()
    }

    private fun pageFile(chapterId: String, number: Int) = File(File(cacheDir, chapterId), number.toString())

    private class Download(val chapterId: String, val job: Job)

    private class Failure(val chapterId: String, val at: TimeSource.Monotonic.ValueTimeMark, val error: Exception)

    companion object {
        private const val PAGE_HOST = "toonlivre.invalid"
        private const val KEPT_CHAPTERS = 4
        private const val PARALLEL_PAGES = 5
        private const val PARALLEL_IMAGES = 4
        private const val TURNSTILE_SITE_KEY = "0x4AAAAAAC_2UGhBWthpfExC"
        private const val TURNSTILE_ACTION = "reader-chapter"
    }
}
