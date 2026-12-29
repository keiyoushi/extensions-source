package eu.kanade.tachiyomi.extension.fr.toonkr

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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class Toonkr : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = browse(page, "popular", null)

    override suspend fun getLatestMangaList(page: Int): MangasPage = browse(page, "recent", null)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val url = "$baseUrl/api/public/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .build()
            val items = client.get(url, Fetch.XHR).parseAs<BrowseDto>().items
            return MangasPage(items.map { it.toSManga(baseUrl) }, hasNextPage = false)
        }
        val sort = filters.firstInstanceOrNull<SortFilter>()?.selected ?: "popular"
        val category = filters.firstInstanceOrNull<GenreFilter>()?.selected?.ifBlank { null }
        return browse(page, sort, category)
    }

    private suspend fun browse(page: Int, sort: String, category: String?): MangasPage {
        val url = "$baseUrl/api/public/browse".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("sort", sort)
            .apply { category?.let { addQueryParameter("category", it) } }
            .build()
        val data = client.get(url, Fetch.XHR).parseAs<BrowseDto>()
        return MangasPage(
            mangas = data.items.map { it.toSManga(baseUrl) },
            hasNextPage = page * PAGE_SIZE < data.total,
        )
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/api/public/categories", Fetch.XHR).parseAs()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<CategoriesDto>()?.items.orEmpty())

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manhwa/${manga.url}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val slug = when (url.pathSegments.firstOrNull()) {
            "manhwa" -> url.pathSegments.getOrNull(1)
            "lire" -> url.pathSegments.getOrNull(1)?.let { chapterId ->
                client.get("$baseUrl/api/public/chapters/$chapterId", Fetch.XHR).parseAs<ChapterRefDto>().seriesSlug
            }
            else -> null
        } ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            if (fetchDetails) {
                client.get("$baseUrl/api/public/series/${manga.url}", Fetch.XHR).parseAs<SeriesDto>().toSManga(baseUrl)
            } else {
                manga
            }
        },
        chapters = {
            if (fetchChapters) {
                client.get("$baseUrl/api/public/series/${manga.url}/chapters", Fetch.XHR)
                    .parseAs<List<ChapterDto>>()
                    .asReversed()
                    .map { it.toSChapter() }
            } else {
                chapters
            }
        },
    )

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/lire/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val base = baseUrl.toHttpUrl()
        return client.get("$baseUrl/api/public/chapters/${chapter.url}/pages", Fetch.XHR)
            .parseAs<List<PageDto>>()
            .mapIndexed { index, page -> Page(index, imageUrl = base.resolve(page.url)!!.toString()) }
    }

    companion object {
        private const val PAGE_SIZE = 24
    }
}
