package eu.kanade.tachiyomi.extension.en.theblank

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import kotlin.time.Duration.Companion.seconds

@Source
abstract class TheBlank : KeiSource() {

    private val apiUrl get() = "$baseUrl/api/partner/v1"

    override val supportsLatest = false

    // The partner API only answers to its agreed User-Agent
    override fun Headers.Builder.configureHeaders(): Headers.Builder = set("User-Agent", USER_AGENT)
        .set("Authorization", "Bearer $API_KEY")

    // 120 requests per minute for the key, images included
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(permits = 2, period = 1.seconds)

    override suspend fun getPopularManga(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestUpdates(page: Int): MangasPage = throw UnsupportedOperationException()

    // The API has no search or sorting, but the whole catalogue fits in one or two pages
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genres = filters.firstInstanceOrNull<GenreFilter>()
        val included = genres?.included.orEmpty()
        val excluded = genres?.excluded.orEmpty()
        val types = filters.firstInstanceOrNull<TypeFilter>()?.checked.orEmpty()
        val statuses = filters.firstInstanceOrNull<StatusFilter>()?.checked.orEmpty()
        val sort = filters.firstInstanceOrNull<SortFilter>()?.state

        val series = fetchAll<SeriesDto>("$apiUrl/series")
            .distinctBy { it.uid }
            .filter { series ->
                val seriesGenres = series.genres.map { it.lowercase() }
                (query.isBlank() || (series.alternativeTitles + series.title).any { it.contains(query.trim(), ignoreCase = true) }) &&
                    seriesGenres.containsAll(included) &&
                    seriesGenres.none { it in excluded } &&
                    (types.isEmpty() || series.type?.lowercase() in types) &&
                    (statuses.isEmpty() || series.status in statuses)
            }
            .let { list ->
                when (sort?.index) {
                    1 -> list.sortedBy { it.updatedAt }
                    2 -> list.sortedBy { it.title.lowercase() }
                    else -> list.sortedBy { it.lastChapterAt }
                }
            }
            .let { if (sort?.ascending == true) it else it.reversed() }

        return MangasPage(series.map { it.toSManga() }, false)
    }

    override fun getMangaUrl(manga: SManga): String = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment("library")
        .addQueryParameter("search", manga.title)
        .toString()

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            if (fetchDetails) {
                client.get("$apiUrl/series/${manga.url}", Fetch.XHR).parseAs<DataResponse<SeriesDto>>().data.toSManga()
            } else {
                manga
            }
        },
        chapters = {
            if (fetchChapters) {
                fetchAll<ChapterDto>("$apiUrl/series/${manga.url}/chapters")
                    .sortedByDescending { it.number }
                    .map { it.toSChapter() }
            } else {
                chapters
            }
        },
    )

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/library"

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get("$apiUrl/chapters/${chapter.url}", Fetch.XHR)
        .parseAs<DataResponse<ChapterPagesDto>>().data.toPages()

    private suspend inline fun <reified T> fetchAll(url: String): List<T> = buildList {
        val firstPage = url.toHttpUrl().newBuilder().addQueryParameter("limit", "100").build()
        var cursor: String? = null
        do {
            val pageUrl = cursor?.let { firstPage.newBuilder().addQueryParameter("cursor", it).build() } ?: firstPage
            val page = client.get(pageUrl, Fetch.XHR).parseAs<ListResponse<T>>()
            addAll(page.data)
            cursor = page.nextCursor
        } while (cursor != null)
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        SortFilter(),
        GenreFilter(),
        TypeFilter(),
        StatusFilter(),
    )
}

private const val USER_AGENT = "TheBlank-Partner-Keiyoushi/1.0 (+partner; tbk-3869481e2821adc16d9c)"
private const val API_KEY = "epk_1dTedOiaKevHqQcUrb8v6lKQ84lGuHzEvU7n1HM5agY"
