package eu.kanade.tachiyomi.extension.fr.nebulascans

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody

@Source
abstract class NebulaScans : KeiSource() {

    override val supportsRelatedMangas get() = true

    override val supportsFilterFetching get() = true

    // The site reads its Supabase database through its own relay, with the public key of its scripts
    private val apiUrl get() = "$baseUrl/api/sb/rest/v1"

    private val apiHeaders
        get() = headersBuilder()
            .set("apikey", API_KEY)
            .set("Authorization", "Bearer $API_KEY")
            .build()

    override suspend fun getPopularMangaList(page: Int) = listSeries(page, "popular")

    override suspend fun getLatestMangaList(page: Int) = listSeries(page, "recent")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = listSeries(page, "recent", query, filters)

    private suspend fun listSeries(page: Int, defaultSort: String, query: String = "", filters: FilterList = FilterList()): MangasPage {
        val genres = filters.firstInstanceOrNull<GenreFilter>()?.state.orEmpty()
        val body = ListSeriesBody(
            query = query.trim().ifEmpty { null }?.replace(LIKE_WILDCARD_REGEX) { "\\" + it.value },
            type = filters.firstInstanceOrNull<TypeFilter>()?.value,
            status = filters.firstInstanceOrNull<StatusFilter>()?.value,
            genreIds = genres.filter { it.isIncluded() }.map { it.id },
            excludedGenreIds = genres.filter { it.isExcluded() }.map { it.id }.ifEmpty { null },
            minChapters = filters.firstInstanceOrNull<MinChaptersFilter>()?.value,
            minYear = filters.firstInstanceOrNull<MinYearFilter>()?.value,
            maxYear = filters.firstInstanceOrNull<MaxYearFilter>()?.value,
            minRating = filters.firstInstanceOrNull<RatingFilter>()?.value,
            sort = filters.firstInstanceOrNull<SortFilter>()?.value ?: defaultSort,
            limit = PAGE_SIZE,
            offset = (page - 1) * PAGE_SIZE,
        )
        val rows = rpc("list_series", body.toJsonRequestBody()).parseAs<List<SeriesDto>>()
        // Novels are text only, their chapters have no pages
        val mangas = rows.filterNot { it.isNovel }.map { it.toSManga() }
        return MangasPage(mangas, page * PAGE_SIZE < (rows.firstOrNull()?.totalCount ?: 0))
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val slug = when (url.pathSegments.first()) {
            "serie", "serie.html" -> url.queryParameter("slug")
            "lecture", "lecture.html" -> url.queryParameter("c")?.let { fetchReaderContext(it)?.chapter?.series?.slug }
            else -> null
        } ?: return null
        val series = fetchSeriesDetails(slug)?.series?.takeUnless { it.isNovel } ?: return null
        return series.toDetailedSManga(fetchTeams(series.id)).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val details = fetchSeriesDetails(manga.url) ?: return SMangaUpdate(manga, emptyList())
        return SMangaUpdate(
            manga = { details.series.toDetailedSManga(fetchTeams(details.series.id)) },
            chapters = { details.chapters.map { it.toSChapter() } },
        )
    }

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val seriesId = manga.memo.getStringOrNull(MEMO_ID)
            ?: fetchSeriesDetails(manga.url)?.series?.id
            ?: return emptyList()
        val similar = rpc("series_similar", SimilarSeriesBody(seriesId, RELATED_LIMIT).toJsonRequestBody())
            .parseAs<List<SimilarSeriesDto>>()
            .map { it.seriesId }
        if (similar.isEmpty()) return emptyList()
        val url = "$apiUrl/series".toHttpUrl().newBuilder()
            .addQueryParameter("select", "id,slug,titre,type,cover_url")
            .addQueryParameter("id", "in.(${similar.joinToString(",")})")
            .addQueryParameter("published", "eq.true")
            .build()
        val series = client.get(url, apiHeaders, Fetch.XHR).parseAs<List<SeriesDto>>().associateBy { it.id }
        return similar.mapNotNull { series[it] }.filterNot { it.isNovel }.map { it.toSManga() }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = fetchReaderContext(chapter.url)?.chapter?.pages.orEmpty()
        .mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl) }

    private suspend fun fetchSeriesDetails(slug: String): SeriesDetailsDto? = rpc("series_details", SeriesDetailsBody(slug).toJsonRequestBody())
        .parseAs<List<SeriesDetailsDto>>()
        .firstOrNull()

    private suspend fun fetchReaderContext(chapterId: String): ReaderContextDto? = rpc("reader_context_v2", ReaderContextBody(chapterId).toJsonRequestBody())
        .parseAs<List<ReaderContextDto>>()
        .firstOrNull()

    // The teams that publish the series on the platform, shown on its page
    private suspend fun fetchTeams(seriesId: String): List<String> {
        val url = "$apiUrl/series_teams".toHttpUrl().newBuilder()
            .addQueryParameter("select", "team:teams(nom)")
            .addQueryParameter("series_id", "eq.$seriesId")
            .build()
        return client.get(url, apiHeaders, Fetch.XHR).parseAs<List<SeriesTeamDto>>().map { it.team.nom }
    }

    private suspend fun rpc(function: String, body: RequestBody) = client.post("$apiUrl/rpc/$function", apiHeaders, Fetch.XHR, body)

    override suspend fun fetchFilterData(): JsonElement {
        val url = "$apiUrl/genres".toHttpUrl().newBuilder()
            .addQueryParameter("select", "id,nom")
            .addQueryParameter("order", "nom.asc")
            .build()
        return client.get(url, apiHeaders, Fetch.XHR).parseAs<List<GenreDto>>().toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<GenreDto>>()
        return FilterList(
            listOfNotNull<Filter<*>>(
                SortFilter(),
                TypeFilter(),
                StatusFilter(),
                RatingFilter(),
                MinChaptersFilter(),
                MinYearFilter(),
                MaxYearFilter(),
                genres?.let { GenreFilter(it) },
            ),
        )
    }

    override fun getMangaUrl(manga: SManga): String = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment("serie")
        .addQueryParameter("slug", manga.url)
        .build()
        .toString()

    override fun getChapterUrl(chapter: SChapter): String = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment("lecture")
        .addQueryParameter("c", chapter.url)
        .build()
        .toString()

    companion object {
        private const val API_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImJ1Y2xpaXpjdXBzdnllbHhyZHFyIiwicm9sZSI6ImFub24iLCJpYXQiOjE3ODI1NjY5NzYsImV4cCI6MjA5ODE0Mjk3Nn0.tGgsyGGMuNy31uKSbCkyzpTq-RUajNFB1UhbzGVWGOU"
        private const val PAGE_SIZE = 24
        private const val RELATED_LIMIT = 15
        const val MEMO_ID = "id"

        // The site escapes the wildcards of its title search the same way
        private val LIKE_WILDCARD_REGEX = Regex("""[\\%_]""")
    }
}
