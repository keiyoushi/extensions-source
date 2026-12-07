package eu.kanade.tachiyomi.extension.id.sektedoujin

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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Source
abstract class SekteDoujin : KeiSource() {
    override fun OkHttpClient.Builder.configureClient() = rateLimit(4)

    // The site has no sortable popular listing, only the eight titles of its "all time" sidebar.
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val bootstrap = client.get("$baseUrl/api/bootstrap", Fetch.XHR).parseAs<BootstrapDto>()
        return MangasPage(bootstrap.popularSidebar.all.map { it.toSManga(baseUrl) }, false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/api/latest".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "24")
            if (query.isNotBlank()) addQueryParameter("q", query.trim())
            filters.firstInstanceOrNull<GenreFilter>()?.value?.let { addQueryParameter("genre", it) }
            filters.firstInstanceOrNull<TypeFilter>()?.value?.let { addQueryParameter("type", it) }
            filters.firstInstanceOrNull<StatusFilter>()?.value?.let { addQueryParameter("status", it) }
        }.build()
        val result = client.get(url, Fetch.XHR).parseAs<LatestDto>()
        return MangasPage(result.items.map { it.toSManga(baseUrl) }, page < result.totalPages)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val segments = url.pathSegments
        if (segments.size < 2 || segments[0] !in setOf("manga", "read")) return null
        return fetchSeries(segments[1]).series.toSManga(baseUrl)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        // Entries from the old WordPress site are stored as "/manga/<slug>/".
        val slug = manga.url.trimEnd('/').substringAfterLast('/')
        val result = fetchSeries(slug)
        return SMangaUpdate(
            manga = result.series.toSManga(baseUrl),
            chapters = result.chapters.map { it.toSChapter(slug) },
        )
    }

    private suspend fun fetchSeries(slug: String): SeriesDto {
        val url = "$baseUrl/api/series".toHttpUrl().newBuilder().addPathSegment(slug).build()
        return client.get(url, Fetch.XHR).parseAs()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val segments = (baseUrl + chapter.url).toHttpUrl().pathSegments
        val url = "$baseUrl/api/read".toHttpUrl().newBuilder()
            .addPathSegment(segments[1])
            .addPathSegment(segments[2].removePrefix("chapter-"))
            .build()
        val result = client.get(url, Fetch.XHR.from(getChapterUrl(chapter))).parseAs<ReadDto>()
        return result.chapter.images.mapIndexed { i, image -> Page(i, imageUrl = image) }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/api/bootstrap", Fetch.XHR)
        .parseAs<BootstrapDto>().genres.map { it.name }.toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull(
            data?.let { GenreFilter(it.parseAs()) },
            TypeFilter(),
            StatusFilter(),
        ),
    )
}
