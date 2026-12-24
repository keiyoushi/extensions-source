package eu.kanade.tachiyomi.extension.th.kurotoon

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

@Source
abstract class KuroToon : KeiSource() {

    override suspend fun getPopularMangaList(page: Int) = getMangaList(page) { addQueryParameter("sort", "views") }

    override suspend fun getLatestMangaList(page: Int) = getMangaList(page) {}

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getMangaList(page) {
        addQueryParameter("search", query)
        filters.filterIsInstance<UrlFilter>().forEach { it.addTo(this) }
    }

    private suspend fun getMangaList(page: Int, parameters: HttpUrl.Builder.() -> Unit): MangasPage {
        val result = getData<SearchPage>("search") {
            addQueryParameter("page", page.toString())
            parameters()
        }
        return MangasPage(result.searchResults.map { it.toSManga() }, result.pagination.hasNext)
    }

    private suspend inline fun <reified T> getData(path: String, parameters: HttpUrl.Builder.() -> Unit = {}): T {
        val url = "$baseUrl/$path/__data.json".toHttpUrl().newBuilder().apply(parameters).build()
        return client.get(url, Fetch.XHR).parseAs<SvelteData>().toJson().parseAs()
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val (type, slug) = url.pathSegments.takeIf { it.size > 1 && it[1].isNotEmpty() } ?: return null
        val comicSlug = when (type) {
            "comic" -> slug
            "read" -> getData<ReaderPage>("read/$slug").comic.slug
            else -> return null
        }
        return getMangaUpdate(SManga(url = comicSlug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = getData<ComicPage>("comic/${manga.url}").recommendedComics.map { it.toSManga() }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/comic/${manga.url}/"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ) = SMangaUpdate(
        manga = { if (fetchDetails) getData<ComicPage>("comic/${manga.url}").comic.toSManga() else manga },
        chapters = { if (fetchChapters) getChapterList(manga) else chapters },
    )

    private suspend fun getChapterList(manga: SManga) = client.get("$baseUrl/api/v1/comics/${manga.url}/chapters", Fetch.XHR)
        .parseAs<ChapterList>().chapters.map { it.toSChapter() }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/read/${chapter.url}/"

    override suspend fun getPageList(chapter: SChapter) = getData<ReaderPage>("read/${chapter.url}").chapter.images
        .mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl) }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData() = getData<SearchPage>("search").filterOptions.genres.toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        SortFilter(),
        StatusFilter(),
        TypeFilter(),
        GenreFilter(data?.parseAs<List<GenreOption>>().orEmpty().filter { it.count > 0 }),
    )
}
