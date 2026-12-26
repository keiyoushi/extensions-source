package eu.kanade.tachiyomi.extension.ar.mangarabi

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

@Source
abstract class Mangarabi : KeiSource() {

    // The site's own limits are 120 API requests and 20 opened chapters a minute
    override fun OkHttpClient.Builder.configureClient() = rateLimit(100, 1.minutes) { it.host == API_HOST }
        .rateLimit(18, 1.minutes) { it.encodedPath.startsWith("/read/") }
        .addInterceptor(::renewImageLink)

    override suspend fun getPopularMangaList(page: Int) = getMangaList("series", page) { addQueryParameter("sort", "popular") }

    override suspend fun getLatestMangaList(page: Int) = getMangaList("series", page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) return getMangaList("search", page) { addQueryParameter("q", query) }
        return getMangaList("series", page) { filters.filterIsInstance<QueryFilter>().forEach { it.addTo(this) } }
    }

    private suspend fun getMangaList(path: String, page: Int, parameters: HttpUrl.Builder.() -> Unit = {}): MangasPage {
        val url = "$API_URL/$path".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .apply(parameters)
            .build()
        val series = client.get(url, Fetch.XHR).parseAs<ListDto<SeriesDto>>()
        return MangasPage(series.data.map { it.toSManga() }, series.hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] !in listOf("manga", "read")) return null
        val slug = url.pathSegments.getOrNull(1)?.ifEmpty { null } ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ) = SMangaUpdate(
        manga = { if (fetchDetails) getMangaDetails(manga.url) else manga },
        chapters = { if (fetchChapters) getChapterList(manga.url) else chapters },
    )

    private suspend fun getMangaDetails(slug: String) = client.get("$API_URL/series/$slug", Fetch.XHR).parseAs<DataDto<DetailsDto>>().data.toSManga()

    private suspend fun getChapterList(slug: String): List<SChapter> = coroutineScope {
        val firstPage = getChapterPage(slug, 1)
        val otherPages = (2..firstPage.lastPage).map { async { getChapterPage(slug, it) } }.awaitAll()
        (listOf(firstPage) + otherPages).flatMap { it.data }.map { it.toSChapter(slug) }
    }

    private suspend fun getChapterPage(slug: String, page: Int) = client.get("$API_URL/series/$slug/chapters?per_page=200&page=$page", Fetch.XHR)
        .parseAs<ListDto<ChapterDto>>()

    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.url}"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/read/${chapter.memo.getString(MANGA_SLUG)}/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        return getImages(chapterUrl).mapIndexed { index, url -> Page(index, chapterUrl, url) }
    }

    private suspend fun getImages(chapterUrl: String): List<String> {
        val document = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()
        val reader = document.extractNextJs<ReaderDto>()!!
        if (!reader.state.isIdle && !reader.state.isWorking) return reader.images

        // The site only gets the images of a chapter once a reader opens it, which takes up to 20 seconds
        if (reader.state.isIdle) requestImages(document, reader.chapterId)
        withTimeoutOrNull(1.minutes) {
            do delay(2.seconds) while (getState(reader.chapterId).isWorking)
        } ?: error("ما زال الموقع يجهّز هذا الفصل، أعد المحاولة بعد قليل")
        return client.get(chapterUrl, Fetch.DOCUMENT).extractNextJs<ReaderDto>()!!.images
    }

    private suspend fun requestImages(document: Document, chapterId: String) {
        val chapterUrl = document.location()
        // The action's id changes when the site is updated
        val actionId = document.select("script[src*=/chunks/]").asReversed().firstNotNullOf {
            val script = client.get(it.absUrl("src"), Fetch.SCRIPT.from(chapterUrl)).body.string()
            ACTION_REGEX.find(script)?.groupValues?.get(1)
        }
        val headers = headersBuilder()
            .set("Accept", "text/x-component")
            .set("Next-Action", actionId)
            .build()
        client.post(chapterUrl, headers, Fetch.XHR.from(chapterUrl), listOf(chapterId).toJsonRequestBody()).close()
    }

    private suspend fun getState(chapterId: String) = client.get("$API_URL/chapters/$chapterId/status", Fetch.XHR).parseAs<DataDto<StateDto>>().data

    override fun getImageRequest(page: Page): Request = super.getImageRequest(page).newBuilder()
        .tag(ChapterUrl::class.java, ChapterUrl(page.url))
        .build()

    // Image links last an hour, and the app keeps the pages of a chapter for longer
    private fun renewImageLink(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val chapterUrl = request.tag(ChapterUrl::class.java)?.value
        if (chapterUrl == null || response.code != 403) return response
        val token = getToken(chapterUrl) ?: return response
        response.close()
        val url = request.url.newBuilder().setQueryParameter(TOKEN, token).build()
        return chain.proceed(request.newBuilder().url(url).build())
    }

    // The last renewed chapter, for its other pages
    private var renewal: Renewal? = null

    @Synchronized
    private fun getToken(chapterUrl: String): String? {
        renewal?.takeIf { it.chapterUrl == chapterUrl && it.time.elapsedNow() < 30.minutes }?.let { return it.token }
        val image = runBlocking { getImages(chapterUrl) }.firstOrNull() ?: return null
        return image.toHttpUrl().queryParameter(TOKEN)!!.also { renewal = Renewal(chapterUrl, it) }
    }

    private class ChapterUrl(val value: String)

    private class Renewal(val chapterUrl: String, val token: String) {
        val time = TimeSource.Monotonic.markNow()
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga) = client.get("$API_URL/series/${manga.url}/recommendations", Fetch.XHR)
        .parseAs<DataDto<List<SeriesDto>>>().data
        .map { it.toSManga() }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$API_URL/genres", Fetch.XHR).parseAs<DataDto<List<GenreDto>>>().data.toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<GenreDto>>())

    companion object {
        private const val API_HOST = "api.mangarabi.com"
        private const val API_URL = "https://$API_HOST/api/v1"
        private const val TOKEN = "t"

        private val ACTION_REGEX = Regex(""""(\w+)",[^"]*"startChapterAction"""")
    }
}

const val MANGA_SLUG = "mangaSlug"
