package eu.kanade.tachiyomi.extension.th.doujinb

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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import kotlin.time.Duration.Companion.days

@Source
abstract class DoujinB : KeiSource() {

    // The manhwa section is browsed in one order, there is no separate latest view.
    override val supportsLatest = false

    // A search reads the whole section, so rate limit the site and keep the pages on disk (they are sent
    // no-store) to avoid hitting the network each time. Images are left out so reading stays fast.
    override fun OkHttpClient.Builder.configureClient() = rateLimit(3) { it.host == baseUrl.toHttpUrl().host && !it.encodedPath.startsWith("/uploads/") }
        .addNetworkInterceptor(::cacheSectionListing)

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = client.get(sectionUrl(page), Fetch.DOCUMENT).asJsoup()
        return MangasPage(document.toMangas(), document.hasNextPage())
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val q = query.trim()
        if (q.isBlank()) return getPopularMangaList(page)

        // The site search mixes every section and its results do not say which, so search the section's own
        // titles, read in full and served from the disk cache.
        val words = q.searchKey().split(WHITESPACE).filter { it.isNotEmpty() }
        val matches = sectionCatalogue().filter { manga ->
            val title = manga.title.searchKey()
            words.all { title.contains(it) }
        }
        return MangasPage(
            matches.drop((page - 1) * PAGE_SIZE).take(PAGE_SIZE),
            page * PAGE_SIZE < matches.size,
        )
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url}/"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val segments = url.pathSegments
        if (url.host != baseUrl.toHttpUrl().host || segments.firstOrNull() != "manga") return null
        val id = segments.getOrNull(1)?.takeIf { it.toIntOrNull() != null } ?: return null
        // Built from the details api, so mark it initialized to save a second fetch when a link is opened.
        return fetchManga(id)?.toSManga()?.apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val data = fetchManga(manga.url) ?: return SMangaUpdate(manga, emptyList())
        return SMangaUpdate(data.toSManga(), data.toChapters())
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val id = chapter.memo.getString("id")
        val rank = chapter.memo.getString("rank")
        return "$baseUrl/manga/$id/chapter/$rank/"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = "$baseUrl/api/manga.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "pages")
            .addQueryParameter("chapter_id", chapter.url)
            .build()
        return client.get(url, Fetch.XHR).parseAs<PagesResponse>().data
            .mapIndexed { index, page -> Page(index, imageUrl = page.url) }
    }

    // The single gate: a series is read only if it is a manhwa with no excluded tag, so nothing else gets in.
    private suspend fun fetchManga(id: String): MangaDto? = client.get(mangaApiUrl(id), Fetch.XHR).parseAs<DetailResponse>().data.takeIf { it.isAllowed() }

    private suspend fun sectionCatalogue(): List<SManga> = coroutineScope {
        val first = client.get(sectionUrl(1), Fetch.DOCUMENT, LISTING_CACHE).asJsoup()
        val mangas = first.toMangas().toMutableList()
        (2..first.lastPage()).chunked(SEARCH_BATCH).forEach { batch ->
            batch.map { async { client.get(sectionUrl(it), Fetch.DOCUMENT, LISTING_CACHE).asJsoup().toMangas() } }
                .awaitAll()
                .forEach { mangas += it }
        }
        mangas
    }

    private fun sectionUrl(page: Int): String = if (page <= 1) "$baseUrl/$SECTION/" else "$baseUrl/$SECTION/page/$page/"

    private fun mangaApiUrl(id: String): HttpUrl = "$baseUrl/api/manga.php".toHttpUrl().newBuilder()
        .addQueryParameter("action", "manga")
        .addQueryParameter("id", id)
        .build()

    private fun Document.toMangas(): List<SManga> = select(".manga-grid a[href*=/manga/]").map {
        SManga(
            url = it.absUrl("href").substringAfter("/manga/").trimEnd('/'),
            title = it.selectFirst(".manga-title")!!.text(),
            thumbnailUrl = it.selectFirst("img.cover-img")?.absUrl("src"),
        )
    }

    // The site clamps past the last page and keeps serving it, so the end is read off the pager, not the cards.
    private fun Document.pager(): MatchResult? = selectFirst(".ms-pg-select option[selected]")?.text()?.let(PAGE_REGEX::find)

    private fun Document.hasNextPage(): Boolean = pager()?.let { it.groupValues[1].toInt() < it.groupValues[2].toInt() } ?: false

    private fun Document.lastPage(): Int = pager()?.groupValues?.get(2)?.toInt() ?: 1

    private fun cacheSectionListing(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (!response.isSuccessful || chain.request().url.pathSegments.firstOrNull() != "category") {
            return response
        }
        return response.newBuilder()
            .header("Cache-Control", "max-age=$LISTING_MAX_AGE")
            .removeHeader("Pragma")
            .removeHeader("Expires")
            .build()
    }

    companion object {
        private const val SECTION = "category/31"
        private const val PAGE_SIZE = 24
        private const val SEARCH_BATCH = 4
        private const val LISTING_MAX_AGE = 600
        private val LISTING_CACHE = CacheControl.Builder().maxStale(1.days).build()
        private val PAGE_REGEX = Regex("""(\d+)\s*/\s*(\d+)""")
        private val WHITESPACE = Regex("""\s+""")
    }
}

private fun String.searchKey(): String = replace('\u2019', '\'').replace('\u2018', '\'').lowercase()
