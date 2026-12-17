package eu.kanade.tachiyomi.extension.tr.okutoon

import eu.kanade.tachiyomi.source.model.Filter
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
abstract class OkuToon : KeiSource() {
    override val altTitlesHeading = "Alternatif Adlar"
    override val linksHeading = "Kaynak"

    private val apiUrl get() = "$baseUrl/api/v1".toHttpUrl()

    private val apiHeaders = headersBuilder()
        .set("Accept", "application/json")
        .set("User-Agent", "okhttp/4.12.0")
        .set("X-OkuToon-Client", "android")
        .build()

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(), PeriodFilter()))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter("updated")))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = apiUrl.newBuilder()
            .addPathSegment("series")
            .addQueryParameter("page", page.toString())
        if (query.isNotBlank()) {
            url.addQueryParameter("q", query.trim())
        }
        filters.filterIsInstance<UrlFilter>().forEach { it.addToUrl(url) }
        val response = apiGet(url.build()).parseAs<SeriesListResponse>()
        return MangasPage(response.data.map { it.toSManga() }, response.hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val host = url.host.removePrefix("www.")
        if (host != baseUrl.toHttpUrl().host && host != "okutoon.com") return null
        val slug = url.pathSegments.first().takeIf { it.isNotEmpty() && it != "tur" } ?: return null
        return getSeries(slug).toSManga(baseUrl).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val series = getSeries(getMangaUrl(manga).toHttpUrl().pathSegments.first())
        return SMangaUpdate(series.toSManga(baseUrl), series.toSChapterList())
    }

    private suspend fun getSeries(slug: String): SeriesDetailsDto {
        val url = apiUrl.newBuilder()
            .addPathSegment("series")
            .addPathSegment(slug)
            .build()
        return apiGet(url).parseAs<SeriesResponse>().data
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (series, number) = getChapterUrl(chapter).toHttpUrl().pathSegments
        val url = apiUrl.newBuilder()
            .addPathSegment("series")
            .addPathSegment(series)
            .addPathSegment("chapters")
            .addPathSegment(number)
            .build()
        return apiGet(url).parseAs<ChapterResponse>().data.pages.mapIndexed { index, page ->
            Page(index, imageUrl = page.imageUrl)
        }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement {
        val url = apiUrl.newBuilder().addPathSegment("categories").build()
        return apiGet(url).parseAs<CategoriesResponse>().data.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOfNotNull(
            SortFilter(),
            PeriodFilter(),
            StatusFilter(),
            TypeFilter(),
            FlagFilter("One-shot", "one_shot"),
            FlagFilter("Doujinshi", "doujinshi"),
            FlagFilter("AI çevirilerini gizle", "hide_ai"),
            Filter.Separator(),
            ChapterCountFilter("En az bölüm", "min_chapters"),
            ChapterCountFilter("En fazla bölüm", "max_chapters"),
            data?.parseAs<List<CategoryDto>>()?.let { categories -> GenreFilter(categories.map { Genre(it.name, it.slug) }) },
        ),
    )

    private suspend fun apiGet(url: HttpUrl) = client.get(url, apiHeaders, Fetch.XHR)
}
