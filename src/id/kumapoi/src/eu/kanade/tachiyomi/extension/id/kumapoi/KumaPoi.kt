package eu.kanade.tachiyomi.extension.id.kumapoi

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Source
abstract class KumaPoi : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = rateLimit(4)

    private val apiUrl get() = "$baseUrl/api"

    // The site ranks only its top eight series, on the home page
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val popular = client.get("$apiUrl/bootstrap", Fetch.XHR).parseAs<BootstrapDto>().popularSidebar.all
        return MangasPage(popular.map { it.toSManga(baseUrl) }, false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$apiUrl/latest".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "24")
            if (query.isNotBlank()) addQueryParameter("q", query.trim())
            filters.filterIsInstance<SelectFilter>().forEach { it.addTo(this) }
        }.build()
        val result = client.get(url, Fetch.XHR).parseAs<LatestDto>()
        return MangasPage(result.items.map { it.toSManga(baseUrl) }, result.page < result.totalPages)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val (section, slug) = url.pathSegments.takeIf { it.size >= 2 } ?: return null
        if (section != "manga" && section != "read") return null
        return fetchSeries(slug).series.toSManga(baseUrl).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val result = fetchSeries(manga.slug)
        val slug = result.series.slug
        return SMangaUpdate(
            result.series.toSManga(baseUrl),
            result.chapters.map { it.toSChapter(slug) },
        )
    }

    private suspend fun fetchSeries(slug: String) = client.get("$apiUrl/series/$slug", Fetch.XHR).parseAs<SeriesDto>()

    private val SManga.slug get() = url.removePrefix("/manga/").trim('/')

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (slug, number) = CHAPTER_URL_REGEX.matchEntire(chapter.url)?.destructured
            ?: throw Exception("Refresh the chapter list: this chapter predates the site's move")
        val url = "$apiUrl/read".toHttpUrl().newBuilder()
            .addPathSegment(slug)
            .addPathSegment(number)
            .build()
        val result = client.get(url, Fetch.XHR.from(chapter.url)).parseAs<ReadDto>()
        return result.chapter.images.mapIndexed { i, image -> Page(i, imageUrl = image) }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiUrl/bootstrap", Fetch.XHR).parseAs<BootstrapDto>()
        .genres.map { it.name }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        buildList {
            add(TypeFilter())
            add(StatusFilter())
            data?.parseAs<List<String>>()?.let { add(GenreFilter(it.toTypedArray())) }
        },
    )

    companion object {
        private val CHAPTER_URL_REGEX = Regex("""/read/([^/]+)/chapter-(.+)""")
    }
}
