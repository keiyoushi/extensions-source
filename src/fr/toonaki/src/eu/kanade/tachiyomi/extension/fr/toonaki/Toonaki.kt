package eu.kanade.tachiyomi.extension.fr.toonaki

import android.util.LruCache
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import java.io.IOException

@Source
abstract class Toonaki : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::expiredPageInterceptor)

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val document = client.get("$baseUrl/fr/updates?page=$page", Fetch.DOCUMENT).asJsoup()
        // The last page has a next button too, which leads back to it, but no number after its own
        val hasNextPage = document.selectFirst("a[aria-current=page] + a")?.text()?.toIntOrNull() != null
        return MangasPage(document.toSMangas(), hasNextPage)
    }

    // The site shows the first 60 results and has no further page
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/fr/search".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) addQueryParameter("q", query.trim())
            filters.filterIsInstance<UrlFilter>().forEach { it.addToUrl(this) }
        }.build()
        return MangasPage(client.get(url, Fetch.DOCUMENT).asJsoup().toSMangas(), hasNextPage = false)
    }

    private fun Document.toSMangas() = select("a:has(img[src*=/webtoons/])").map {
        val cover = it.selectFirst("img")!!
        SManga(
            url = it.absUrl("href").toHttpUrl().pathSegments[1],
            title = cover.attr("alt"),
            thumbnailUrl = cover.absUrl("src"),
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf(SLUG_REGEX::containsMatchIn) ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/fr/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val chapterList = document.extractNextJs<ChapterListDto>()!!
        return SMangaUpdate(document.toSManga(manga.url, chapterList), chapterList.toSChapters(manga.url, isLoggedIn()))
    }

    // Series pages are the same for everyone and always say logged out
    private fun isLoggedIn() = client.cookieJar.loadForRequest(baseUrl.toHttpUrl()).any { it.name == SESSION_COOKIE }

    private fun Document.toSManga(slug: String, chapterList: ChapterListDto): SManga {
        val series = selectFirst("script[type=application/ld+json]:containsData(CreativeWorkSeries)")!!.data().parseAs<SeriesDto>()
        val header = selectFirst("h1")!!.parent()!!
        val type = header.selectFirst("a[href*=/origine/]")?.text()
        fun count(label: String) = header.selectFirst("span:contains($label)")?.text()?.parseCount()
        return series.toSManga(slug).apply {
            author = header.selectFirst("p:matches(^Par )")?.text()?.removePrefix("Par ")
            status = chapterList.status
            originalLanguage = comicTypeLanguage(type)
            genres = listOfNotNull(type) + genres
            externalLinks = chapterList.officialLinks
            stats = SManga.Stats(views = count("Vues"), likes = count("Likes"), followers = count("Suivis"))
        }
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .toSMangas()
        .distinctBy { it.url }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/fr/${chapter.memo.getString(MEMO_SLUG)}/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        return getPageUrls(chapterUrl).mapIndexed { i, url ->
            // Index and chapter for expiredPageInterceptor
            Page(i, imageUrl = url.newBuilder().fragment("$i|$chapterUrl").build().toString())
        }
    }

    private suspend fun getPageUrls(chapterUrl: String): List<HttpUrl> {
        val document = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()
        val reader = document.extractNextJs<ReaderDto>()
        if (reader == null && !document.extractNextJs<SessionDto>()!!.isLoggedIn) {
            throw IOException("Connectez-vous à Toonaki dans la WebView pour lire")
        }
        return reader?.pages.orEmpty().map { it.imageUrl.toHttpUrl() }
    }

    private val refreshedPages = LruCache<String, List<HttpUrl>>(5)
    private val refreshMutex = Mutex()

    // Page urls are signed for six hours, while the app keeps them in its page list cache
    private fun expiredPageInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val (index, chapterUrl) = request.url.fragment?.split('|') ?: return chain.proceed(request)
        var url = request.url.newBuilder().fragment(null).build()
        var response = chain.proceed(request)
        // A refreshed list can have expired too
        repeat(2) {
            if (response.code != 403) return response
            val pages = runCatching { runBlocking { refreshPages(chapterUrl, url) } }.onFailure { response.close() }.getOrThrow()
            // No such page anymore when the chapter was locked in the meantime
            url = pages.getOrNull(index.toInt()) ?: return response
            response.close()
            response = chain.proceed(request.newBuilder().url(url).build())
        }
        return response
    }

    private suspend fun refreshPages(chapterUrl: String, expiredUrl: HttpUrl) = refreshMutex.withLock {
        refreshedPages[chapterUrl]?.takeIf { expiredUrl !in it }
            ?: getPageUrls(chapterUrl).also { refreshedPages.put(chapterUrl, it) }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData() = client.get("$baseUrl/fr/search", Fetch.DOCUMENT)
        .extractNextJs<GenreListDto>()!!
        .allGenres.map { it.name }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = getFilters(data?.parseAs<List<String>>())

    companion object {
        private const val SESSION_COOKIE = "__Secure-authjs.session-token"
        private val SLUG_REGEX = Regex("""-\d{4}$""")
    }
}
