package eu.kanade.tachiyomi.extension.en.manhwaz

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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Source
abstract class Manhwaz : KeiSource() {

    // Content API behind the site
    private val apiUrl = "https://api.qtoon.ai/api/v1"

    override fun OkHttpClient.Builder.configureClient() = rateLimit(15) { it.host == apiUrl.toHttpUrl().host }

    override suspend fun getPopularMangaList(page: Int) = getSeriesList(page, sort = "popular")

    override suspend fun getLatestMangaList(page: Int) = getSeriesList(page, sort = "latest")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getSeriesList(
        page = page,
        sort = filters.firstInstanceOrNull<SortFilter>()?.value,
        query = query.trim().ifEmpty { null },
        status = filters.firstInstanceOrNull<StatusFilter>()?.value,
        genre = filters.firstInstanceOrNull<GenreFilter>()?.value,
    )

    private suspend fun getSeriesList(
        page: Int,
        sort: String?,
        query: String? = null,
        status: String? = null,
        genre: String? = null,
    ): MangasPage {
        val url = "$apiUrl/series".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("page_size", "60")
            .apply {
                listOf("sort" to sort, "q" to query, "status" to status, "genre" to genre).forEach { (name, value) ->
                    value?.let { addQueryParameter(name, it) }
                }
            }
            .build()
        val result = client.get(url, Fetch.XHR).parseAs<SeriesListDto>()
        return MangasPage(result.items.map { it.toSManga() }, page < result.totalPages)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "webtoon") return null
        val slug = url.pathSegments.getOrNull(1)?.ifEmpty { null } ?: return null
        return getSeries(slug).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.slug
        return SMangaUpdate(
            manga = { if (fetchDetails) getSeries(slug) else manga },
            chapters = { if (fetchChapters) getChapters(slug) else chapters },
        )
    }

    private val SManga.slug get() = getMangaUrl(this).toHttpUrl().pathSegments[1]

    private suspend fun getSeries(slug: String) = client.get("$apiUrl/series/$slug", Fetch.XHR).parseAs<SeriesDto>().toSManga()

    private suspend fun getChapters(slug: String): List<SChapter> = buildList {
        var page = 1
        do {
            val result = client.get("$apiUrl/series/$slug/chapters?page=$page&page_size=200&order=desc", Fetch.XHR)
                .parseAs<ChapterListDto>()
            addAll(result.items)
        } while (page++ < result.totalPages)
    }.newestFirst().map { it.toSChapter(slug) }

    // By number, with side stories and notices, which have none, kept after the chapter they follow
    private fun List<ChapterDto>.newestFirst(): List<ChapterDto> {
        var number = -1.0
        return sortedByDescending { it.sortOrder }
            .map { chapter ->
                number = chapter.chapterNumber ?: number
                number to chapter
            }
            .sortedBy { it.first }
            .map { it.second }
            .asReversed()
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get("$apiUrl/series/${manga.slug}/recommendations", Fetch.XHR)
        .parseAs<RecommendationsDto>()
        .items.map { it.toSManga() }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (_, slug, chapterSlug) = getChapterUrl(chapter).toHttpUrl().pathSegments
        val chapterId = client.get("$apiUrl/series/$slug/chapters/$chapterSlug", Fetch.XHR).parseAs<ChapterDto>().id
        return client.get("$apiUrl/chapters/$chapterId/pages", Fetch.XHR).parseAs<PageListDto>()
            .pages.mapIndexed { index, page -> Page(index, imageUrl = page.imageUrl) }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/genre", Fetch.DOCUMENT).asJsoup()
        .select("main a[href^=/genre/]")
        .associate { it.text() to it.absUrl("href").toHttpUrl().pathSegments[1] }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<Map<String, String>>()?.toList()
        return FilterList(listOfNotNull(SortFilter(), StatusFilter(), genres?.let(::GenreFilter)))
    }
}
