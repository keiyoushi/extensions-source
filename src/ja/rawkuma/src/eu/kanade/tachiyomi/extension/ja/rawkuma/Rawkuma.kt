package eu.kanade.tachiyomi.extension.ja.rawkuma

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Source
abstract class Rawkuma : KeiSource() {

    override val supportRelatedMangasBySearch = true

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSeriesList(page) {
        addQueryParameter("sort", "views")
        addQueryParameter("order", "desc")
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSeriesList(page) {
        addQueryParameter("sort", "updated")
        addQueryParameter("order", "desc")
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = getSeriesList(page) {
        if (query.isNotBlank()) {
            addQueryParameter("q", query.trim())
        }
        filters.filterIsInstance<UriFilter>().forEach { it.addToUri(this) }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments.filter { it.isNotEmpty() }
        if (segments.size < 2 || segments[0] !in listOf("series", "manga")) return null
        return getMangaDetails(segments[1]).apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/series".toHttpUrl().newBuilder()
        .addPathSegment(manga.slug())
        .build()
        .toString()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.slug()
        return SMangaUpdate(
            manga = { if (fetchDetails) getMangaDetails(slug) else manga },
            chapters = { if (fetchChapters) getChapterList(slug) else chapters },
        )
    }

    private suspend fun getMangaDetails(slug: String): SManga {
        val url = "$baseUrl/api/v1/series".toHttpUrl().newBuilder()
            .addPathSegment(slug)
            .build()
        return client.get(url, Fetch.XHR)
            .parseAs<ApiResponse<SeriesDetailDto>>()
            .requireData()
            .toSManga(baseUrl)
    }

    private suspend fun getChapterList(slug: String): List<SChapter> {
        val firstResponse = fetchChaptersPage(slug, 1)
        val chapters = firstResponse.requireData().mapTo(mutableListOf()) { it.toSChapter(slug) }
        val totalPages = firstResponse.pagination?.totalPages ?: 1

        for (page in 2..totalPages) {
            fetchChaptersPage(slug, page).requireData().mapTo(chapters) { it.toSChapter(slug) }
        }
        return chapters
    }

    private suspend fun fetchChaptersPage(slug: String, page: Int): ApiResponse<List<ChapterDto>> {
        val url = "$baseUrl/api/v1/series".toHttpUrl().newBuilder()
            .addPathSegment(slug)
            .addPathSegment("chapters")
            .addQueryParameter("limit", CHAPTER_PAGE_LIMIT.toString())
            .addQueryParameter("page", page.toString())
            .build()
        return client.get(url, Fetch.XHR).parseAs()
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val (slug, number) = chapter.parseKey()
        return "$baseUrl/series".toHttpUrl().newBuilder()
            .addPathSegment(slug)
            .addPathSegment("chapter")
            .addPathSegment(number)
            .build()
            .toString()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (slug, number) = chapter.parseKey()
        val url = "$baseUrl/api/v1/series".toHttpUrl().newBuilder()
            .addPathSegment(slug)
            .addPathSegment("chapters")
            .addPathSegment(number)
            .build()

        return client.get(url, Fetch.XHR.from(getChapterUrl(chapter)))
            .parseAs<ApiResponse<ChapterDetailDto>>()
            .requireData()
            .images
            .sortedBy { it.imageIndex }
            .mapIndexed { idx, image -> Page(idx, imageUrl = image.url) }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/api/v1/genres", Fetch.XHR)
        .parseAs<ApiResponse<List<GenreDto>>>()
        .requireData()
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<GenreDto>>().orEmpty()
        return FilterList(
            listOfNotNull(
                SortFilter(),
                TypeFilter(),
                StatusFilter(),
                genres.takeIf { it.isNotEmpty() }?.let(::GenreFilter),
            ),
        )
    }

    private suspend fun getSeriesList(page: Int, configure: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$baseUrl/api/v1/series".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", SERIES_PAGE_LIMIT.toString())
            .apply(configure)
            .build()
        val response = client.get(url, Fetch.XHR).parseAs<ApiResponse<List<SeriesItemDto>>>()
        return MangasPage(
            mangas = response.requireData().map { it.toSManga() },
            hasNextPage = response.pagination?.hasNextPage == true,
        )
    }

    // Older versions stored "/manga/<slug>", an absolute URL, or a natsuid JSON blob.
    private fun SManga.slug(): String {
        val raw = url.trim()
        return when {
            raw.startsWith("{") -> raw.parseAs<LegacyMangaUrlDto>().slug
            raw.startsWith("http") -> raw.toHttpUrlOrNull()?.pathSegments?.getOrNull(1) ?: raw
            else -> raw.removePrefix("/manga/").removePrefix("/series/").removePrefix("/")
        }.trim('/')
    }

    private fun SChapter.parseKey(): Pair<String, String> {
        val match = CHAPTER_KEY_REGEX.find(url) ?: throw Exception("Refresh the chapter list")
        return match.groupValues[1] to match.groupValues[2]
    }

    companion object {
        private const val SERIES_PAGE_LIMIT = 20
        private const val CHAPTER_PAGE_LIMIT = 200
        private val CHAPTER_KEY_REGEX = Regex("""/manga/([^/]+)/chapter-([\d.]+)\.\d+/?$""")
    }
}
