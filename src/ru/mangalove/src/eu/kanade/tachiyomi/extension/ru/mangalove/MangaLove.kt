package eu.kanade.tachiyomi.extension.ru.mangalove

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
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import kotlin.time.Duration.Companion.minutes

@Source
abstract class MangaLove : KeiSource() {

    private val apiUrl get() = "$baseUrl/api/v1"

    // Many chapters are MangaDex's, which gives the site the pages of about 40 a minute
    override fun OkHttpClient.Builder.configureClient() = rateLimit(30, 1.minutes) { it.pathSegments.last() == "pages" }

    override suspend fun getPopularMangaList(page: Int) = getMangaList(page) { addQueryParameter("sort", "followedCount") }

    override suspend fun getLatestMangaList(page: Int) = getMangaList(page) { addQueryParameter("sort", "siteLatest") }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getMangaList(page) {
        if (query.isNotBlank()) addQueryParameter("q", query)
        filters.filterIsInstance<QueryFilter>().forEach { it.addTo(this) }
    }

    private suspend fun getMangaList(page: Int, parameters: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$apiUrl/manga/catalog".toHttpUrl().newBuilder()
            .addQueryParameter("lang", "ru")
            .addQueryParameter("translation", "ru")
            // The site gives no chapters for licensed titles
            .addQueryParameter("licensed", "exclude")
            .addQueryParameter("per_page", "30")
            .addQueryParameter("page", page.toString())
            .apply(parameters)
            .build()
        val catalog = get<CatalogDto>(url)
        return MangasPage(catalog.manga.map { it.toSManga(baseUrl) }, catalog.hasMore)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "manga") return null
        val id = url.pathSegments.getOrNull(1)?.ifEmpty { null } ?: return null
        return getMangaUpdate(SManga(url = id, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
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

    private suspend fun getMangaDetails(id: String): SManga = coroutineScope {
        val manga = async { get<DetailsDto>("$apiUrl/manga/$id?lang=ru".toHttpUrl()) }
        val tags = async { get<TagsDto>("$apiUrl/title-tags/manga/$id".toHttpUrl()).tags }
        manga.await().toSManga(baseUrl, tags.await())
    }

    private suspend fun getChapterList(mangaId: String): List<SChapter> = coroutineScope {
        val firstPage = getChapterPage(mangaId, 1)
        // A title without Russian chapters gets its English ones
        if (firstPage.language != "ru") return@coroutineScope emptyList()
        val otherPages = (2..pageCount(firstPage.total)).map { async { getChapterPage(mangaId, it) } }
        val otherTeams = firstPage.branches.filter { it.isAlt }.flatMap { branch ->
            (1..pageCount(branch.chapters)).map { async { getChapterPage(mangaId, it, branch.id) } }
        }
        (listOf(firstPage) + (otherPages + otherTeams).awaitAll())
            .flatMap { it.chapters }
            .sortedByDescending { it.number }
            .map { it.toSChapter(mangaId) }
    }

    private fun pageCount(chapters: Int) = (chapters + CHAPTERS_PER_PAGE - 1) / CHAPTERS_PER_PAGE

    private suspend fun getChapterPage(mangaId: String, page: Int, branch: Int? = null): ChapterListDto {
        val url = "$apiUrl/manga/$mangaId/chapters?lang=ru&page=$page".toHttpUrl().newBuilder()
        branch?.let { url.addQueryParameter("branch", it.toString()) }
        return get(url.build())
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.url}"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/manga/${chapter.memo.getString(MANGA_ID)}/chapter/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = "$apiUrl/manga/${chapter.memo.getString(MANGA_ID)}/chapters/${chapter.url}/pages?quality=data".toHttpUrl()
        return get<PagesDto>(url).pages.mapIndexed { index, image -> Page(index, imageUrl = image) }
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga) = get<RelatedDto>("$apiUrl/manga/${manga.url}/similar?limit=12&lang=ru".toHttpUrl())
        .similar.map { it.toSManga(baseUrl) }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = coroutineScope {
        val tags = async { get<TagsDto>("$apiUrl/title-tags".toHttpUrl()).tags }
        val teams = async { get<TeamsDto>("$apiUrl/translators/teams".toHttpUrl()).teams }
        FilterData(tags.await().filter { it.titles != 0 }, teams.await().filter { it.titles != 0 }).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs())

    private suspend inline fun <reified T> get(url: HttpUrl): T {
        val headers = headersBuilder().set("X-API-Key", API_KEY).build()
        return client.get(url, headers, Fetch.XHR).parseAs()
    }

    companion object {
        // The one every visitor's page sends
        private const val API_KEY = "a5e6bd2ad6b0b838a4d332757981f03a5639c937c4d92a9af9ddf7e330da94ad"
        private const val CHAPTERS_PER_PAGE = 100
    }
}

const val MANGA_ID = "mangaId"
