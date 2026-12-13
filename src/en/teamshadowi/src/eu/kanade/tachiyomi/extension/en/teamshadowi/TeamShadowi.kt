package eu.kanade.tachiyomi.extension.en.teamshadowi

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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstance
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

@Source
abstract class TeamShadowi : KeiSource() {

    private val rscHeaders get() = headersBuilder().set("rsc", "1").build()

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchMangaPage(page, "rating")

    override suspend fun getLatestMangaList(page: Int): MangasPage = fetchMangaPage(page, "created")

    private suspend fun fetchMangaPage(page: Int, sortBy: String, genre: String = "all"): MangasPage {
        val url = "$baseUrl/api/series/popular".toHttpUrl().newBuilder()
            .addQueryParameter("timePeriod", "all")
            .addQueryParameter("genre", genre)
            .addQueryParameter("sortBy", sortBy)
            .addQueryParameter("offset", ((page - 1) * 20).toString())
            .addQueryParameter("limit", "20")
            .build()

        val result = client.get(url, Fetch.XHR).parseAs<SeriesResponse>()
        return MangasPage(result.data.map { it.toSManga() }, result.hasMore)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = if (query.isNotBlank()) {
        val url = "$baseUrl/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .build()

        val result = client.get(url, Fetch.XHR).parseAs<SearchResponse>()
        MangasPage(result.series.map { it.toSManga() }, false)
    } else {
        fetchMangaPage(
            page,
            sortBy = filters.firstInstance<SortFilter>().toUriPart(),
            genre = filters.firstInstance<GenreFilter>().toUriPart(),
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "series") {
            return null
        }

        val slug = url.pathSegments.getOrNull(1) ?: return null
        val manga = SManga(url = "/series/$slug", title = "")

        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false)
            .manga()
            .apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val data = client.get(getMangaUrl(manga), rscHeaders, Fetch.XHR).extractNextJs<PublicDataSeries>()!!

        val series = data.series
        val newManga = SManga(
            url = manga.url,
            title = series.title,
            description = MarkdownDescription.Builder().description(series.description).build(),
            thumbnailUrl = series.thumbnailUrl,
            status = series.status.toStatus(),
            genres = (series.genres.orEmpty() + series.tags.orEmpty()).distinct(),
        )

        val slug = manga.url.substringAfterLast('/')
        val chapters = data.chapters.map { chapter ->
            val number = chapter.number.toString().removeSuffix(".0")
            SChapter(
                url = "/read/$slug/$number",
                name = if (chapter.title.isNullOrBlank()) "Chapter $number" else "Chapter $number: ${chapter.title}",
                chapterNumber = chapter.number,
                dateUpload = Instant.tryParse(chapter.createdAt),
            )
        }.reversed()

        return SMangaUpdate(newManga, chapters)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val pages = client.get(getChapterUrl(chapter), rscHeaders, Fetch.XHR)
            .extractNextJs<PublicDataChapter>()!!
            .pages

        return pages.mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        SortFilter(),
        GenreFilter(),
    )
}
