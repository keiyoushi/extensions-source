package eu.kanade.tachiyomi.extension.vi.hentaicube

import eu.kanade.tachiyomi.multisrc.madara.GenreRoute
import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import java.io.IOException
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

@Source
abstract class HentaiCB : Madara() {
    override val chapterDateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)
    override val chapterMode = ChapterMode.MangaAjaxPaginated
    override val filterNonMangaItems = false
    override val mangaSubString = "read"

    override val mangaDetailsSelectorAuthor = "div.author-content a[rel=tag]"

    // Series pages come in two layouts: the second selector of each pair is for the one with a heading per field
    override val mangaDetailsSelectorStatus = ".manga-status-badge, .post-content_item:has(h5:contains(Tình trạng)) .summary-content"
    override val altNameSelector = ".post-content_item.alternative .summary-content, .post-content_item:has(h5:contains(Tên khác)) .summary-content"
    override val hiatusStatus = super.hiatusStatus + "tạm ngưng"

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::renewExpiredImage)
        .rateLimit(3) { it.host == baseUrl.toHttpUrl().host && it.pathSegments.first() != "wp-content" }

    // The site's hub redirects to its current domain: same name, another TLD
    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> {
        val current = client.newBuilder().followRedirects(false).build()
            .get(HUB_URL, Fetch.DOCUMENT, ensureSuccess = false)
            .use { it.header("Location") }
            ?.toHttpUrlOrNull()
            ?: return emptyList()
        val siteName = HUB_URL.toHttpUrl().host.substringBefore('.')
        return if (current.host.substringBeforeLast('.') == siteName) listOf(current.toString()) else emptyList()
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val queryFixed = query
            .replace("–", "-")
            .replace("’", "'")
            .replace("“", "\"")
            .replace("”", "\"")
            .replace("…", "...")

        return super.getSearchMangaList(page, queryFixed, filters)
    }

    override fun processThumbnail(url: String?, fromSearch: Boolean): String? = url?.withoutWordPressSize()

    override fun parseDetails(document: Document, id: String, preserveUrl: String?): SManga = super.parseDetails(document, id, preserveUrl).apply {
        // The site lists its translation groups as artists
        artist = null
        extraInfo = listOf(SManga.ExtraInfo("Dịch", document.select(mangaDetailsSelectorArtist).eachText()))
        document.selectFirst(".post-content_item:has(h5:matchesOwn(^Loại$)) .summary-content")?.let {
            genres = (genres + it.text().split(", ")).distinctBy(String::lowercase)
        }
        // Unrated series show 0
        val votes = document.selectFirst("#countrate")?.text()?.toIntOrNull()
        rating = SManga.Rating.of(document.selectFirst("#averagerate")?.text()?.toDoubleOrNull(), 5, votes).takeIf { votes != 0 }
        stats = SManga.Stats(
            views = document.selectFirst(".stat-views .stat-value, .manga-rate-view-comment .item:has(.ion-ios-eye)")?.text()?.parseCount(),
            followers = document.selectFirst(".stat-bookmarks .stat-value")?.text()?.parseCount(),
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        return fetchImageUrls(chapterUrl).mapIndexed { index, imageUrl -> Page(index, chapterUrl, imageUrl = imageUrl) }
    }

    private suspend fun fetchImageUrls(chapterUrl: String): List<String> {
        val reader = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup().selectFirst(".msr-reader")
            ?: throw Exception("Không tìm thấy trình đọc truyện")
        val apiUrl = reader.absUrl("data-msr-api")
        val apiHeaders = headersBuilder()
            .set("Accept", "application/json")
            .set("X-MSR-Request", "1")
            .build()
        val fetch = Fetch.XHR.from(chapterUrl)
        val pagesRequest = PagesRequest(
            manga = reader.attr("data-msr-manga").toInt(),
            chapter = reader.attr("data-msr-chapter").toInt(),
        ).toJsonRequestBody()

        val response = try {
            client.post("${apiUrl}pages", apiHeaders, fetch, pagesRequest)
        } catch (e: HttpException) {
            if (e.code != 401) throw e
            val token = getTurnstileToken(chapterUrl, reader.attr("data-msr-key"), action = "msr_read")
            client.post("${apiUrl}verify", apiHeaders, fetch, VerifyRequest(token).toJsonRequestBody()).close()
            client.post("${apiUrl}pages", apiHeaders, fetch, pagesRequest)
        }
        // The site's JSON starts with a byte order mark
        return response.parseAs<PagesResponse> { it.removePrefix("\uFEFF") }.items
    }

    // Image links expire after about 3 minutes; the referer is their chapter
    private fun renewExpiredImage(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.queryParameter("expires") == null) return chain.proceed(request)

        val chapterUrl = request.header("Referer")!!
        val path = request.url.encodedPath
        val renewedUrl = renewed?.takeIf { it.isValidFor(chapterUrl) }?.urls?.get(path)
        val response = chain.proceed(request.newBuilder().url(renewedUrl ?: request.url).build())
        if (response.code != 410) return response
        response.close()

        val url = renewImages(chapterUrl)[path] ?: throw IOException("Hãy xóa bộ nhớ đệm chương rồi mở lại chương")
        return chain.proceed(request.newBuilder().url(url).build())
    }

    // Last renewed chapter; the app's saved page list keeps the expired links
    @Volatile
    private var renewed: RenewedImages? = null

    @Synchronized
    private fun renewImages(chapterUrl: String): Map<String, HttpUrl> {
        renewed?.takeIf { it.isValidFor(chapterUrl) }?.let { return it.urls }
        val fetchedAt = TimeSource.Monotonic.markNow()
        val urls = try {
            runBlocking { fetchImageUrls(chapterUrl) }.map { it.toHttpUrl() }.associateBy { it.encodedPath }
        } catch (e: Exception) {
            throw e as? IOException ?: IOException(e.message, e)
        }
        renewed = RenewedImages(chapterUrl, fetchedAt, urls)
        return urls
    }

    private class RenewedImages(private val chapterUrl: String, private val fetchedAt: TimeMark, val urls: Map<String, HttpUrl>) {
        fun isValidFor(chapterUrl: String) = this.chapterUrl == chapterUrl && fetchedAt.elapsedNow() < RENEWED_TTL
    }

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/the-loai-genres/", Fetch.DOCUMENT).asJsoup()
        .select(".layout-list a.title")
        .map {
            val url = it.absUrl("href").toHttpUrl()
            GenreRoute(it.attr("title"), url.pathSegments[1], url.encodedPath)
        }
        .toJsonElement()

    companion object {
        private const val HUB_URL = "https://2tencb.com/"
        private val RENEWED_TTL = 2.minutes
    }
}
