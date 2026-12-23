package eu.kanade.tachiyomi.extension.en.neonichiban

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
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
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Source
abstract class NeonIchiban :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    private val apiUrl get() = "$baseUrl/api/ni"

    override val supportsLatest = false

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(SignedImageInterceptor(::getImageUrls))
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(ShowFilter(), SortFilter()))

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = when (filters.firstInstance<ShowFilter>().selected) {
        Show.ALL -> getSeriesRuns(page) {
            val sort = filters.firstInstance<SortFilter>()
            addQueryParameter("order_by", sort.orderBy)
            addQueryParameter("direction", sort.direction)
            if (query.isNotEmpty()) addQueryParameter("filter[title]", query)
            filters.firstInstanceOrNull<PublisherFilter>()?.selected?.let { addQueryParameter("filter[publisher_slug]", it) }
        }
        Show.ISSUES -> getIssueSeriesRuns(page) {
            if (query.isNotEmpty()) addQueryParameter("filter[q]", query)
        }
        Show.FREE -> getIssueSeriesRuns(page) {
            addQueryParameter("filter[free]", "true")
            addQueryParameter("order_by", "full_title")
            addQueryParameter("direction", "ASC")
            if (query.isNotEmpty()) addQueryParameter("filter[title]", query)
        }
        Show.COLLECTION -> getCollection(page)
    }

    private suspend fun getSeriesRuns(page: Int, query: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$apiUrl/series_run".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            addQueryParameter("per_page", "50")
            query()
        }.build()
        val data = client.get(url, Fetch.XHR).parseAs<SeriesRunListDto>()
        return MangasPage(data.seriesRuns.map { it.toSManga() }, page < data.pagesCount)
    }

    // The issue list doesn't name the series run, only the issue itself does
    private suspend fun getIssueSeriesRuns(page: Int, query: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$apiUrl/issues".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            query()
        }.build()
        val data = client.get(url, Fetch.XHR).parseAs<IssueListDto>()
        val mangas = coroutineScope {
            data.issues.map { async { getIssue(it.id).seriesRun.toSManga() } }.awaitAll()
        }
        return MangasPage(mangas.distinctBy { it.url }, page < data.pagesCount)
    }

    private suspend fun getCollection(page: Int): MangasPage {
        val url = "$apiUrl/collection/library/series_runs".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .build()
        val data = getOrNull<CollectionDto>(url, 401) ?: throw Exception("Log in via WebView to see your collection")
        val mangas = coroutineScope {
            data.seriesRuns.map { async { getSeriesRun(it.uuid).toSManga() } }.awaitAll()
        }
        return MangasPage(mangas, page < data.pagesCount)
    }

    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "series") return super.getMangasByUrl(url, page)
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return MangasPage(emptyList(), false)
        val series = getSeries(slug)
        return getSeriesRuns(page) { addQueryParameter("filter[series_id]", series.id.toString()) }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val id = url.pathSegments.getOrNull(1)?.toIntOrNull() ?: return null
        return when (url.pathSegments[0]) {
            "series-run" -> getDetails(id.toString())
            "item" -> getDetails(getIssue(id).seriesRun.id.toString())
            else -> null
        }?.apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) getDetails(manga.url) else manga },
        chapters = { if (fetchChapters) getChapterList(manga.url) else chapters },
    )

    // Credits, genres and the age rating are only on the issues; the site shows the first one's
    private suspend fun getDetails(id: String): SManga = coroutineScope {
        val firstIssue = async { getIssues(id, page = 1, size = 1, direction = "ASC").issues.firstOrNull()?.let { getIssue(it.id) } }
        val seriesRun = getSeriesRun(id)
        // The series inside the run has no description, and says "ltr" for right-to-left manga
        val series = getSeries(seriesRun.series!!.id.toString())
        seriesRun.toSManga(series, firstIssue.await())
    }

    private suspend fun getChapterList(id: String): List<SChapter> = coroutineScope {
        val owned = async { getOwnedIssues() }
        val firstPage = getIssues(id, 1, CHAPTER_PAGE_SIZE, "DESC")
        val otherPages = (2..firstPage.pagesCount).map { async { getIssues(id, it, CHAPTER_PAGE_SIZE, "DESC") } }.awaitAll()
        val ownedUuids = owned.await()
        val hidePaid = preferences.getBoolean(HIDE_PAID_PREF, false)
        (listOf(firstPage) + otherPages)
            .flatMap { it.issues }
            .map { it.toSChapter(it.uuid in ownedUuids) }
            .filter { !hidePaid || PAID_KEY !in it.memo }
    }

    private suspend fun getIssues(seriesRunId: String, page: Int, size: Int, direction: String): IssueListDto {
        val url = "$apiUrl/issues".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("per_page", size.toString())
            .addQueryParameter("filter[series_run_id]", seriesRunId)
            .addQueryParameter("order_by", "original_publication_date")
            .addQueryParameter("direction", direction)
            .build()
        return client.get(url, Fetch.XHR).parseAs()
    }

    private suspend fun getOwnedIssues(): Set<String> = getOrNull<OwnedDto>("$apiUrl/collection/owned_uuids".toHttpUrl(), 401)?.uuids.orEmpty()

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/series-run/${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/item/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val urls = getFullIssue(chapter.url)
            ?: if (PAID_KEY in chapter.memo) getPreview(chapter.url) else throw Exception("Log in via WebView and add this issue to your collection to read it")
        return urls.mapIndexed { index, url -> Page(index, imageUrl = "$url#${chapter.url}") }
    }

    private suspend fun getImageUrls(issueId: String): List<String> = getFullIssue(issueId) ?: getPreview(issueId)

    // null when the issue isn't in the collection of the logged in user
    private suspend fun getFullIssue(id: String): List<String>? = getOrNull<ReaderDto>("$baseUrl/api/reader/frameflow/$id".toHttpUrl(), 401, 404)?.imageUrls

    private suspend fun getPreview(id: String): List<String> = client.get("$baseUrl/api/reader/frameflow/$id/preview", Fetch.XHR).parseAs<ReaderDto>().imageUrls

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val seriesId = getSeriesRun(manga.url).series!!.id
        return getSeriesRuns(1) { addQueryParameter("filter[series_id]", seriesId.toString()) }.mangas.filter { it.url != manga.url }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement {
        val url = "$apiUrl/publishers".toHttpUrl().newBuilder()
            .addQueryParameter("per_page", "100")
            .addQueryParameter("order_by", "name")
            .addQueryParameter("direction", "ASC")
            .build()
        return client.get(url, Fetch.XHR).parseAs<PublisherListDto>().publishers.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull(
            Filter.Header("Text search doesn't apply to My collection"),
            ShowFilter(),
            SortFilter(),
            data?.parseAs<List<PublisherDto>>()?.let(::PublisherFilter),
        ),
    )

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = HIDE_PAID_PREF
            title = "Hide paid issues"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    private suspend fun getIssue(id: Int) = client.get("$apiUrl/issues/$id", Fetch.XHR).parseAs<IssueResponseDto>().issue

    private suspend fun getSeriesRun(id: String) = client.get("$apiUrl/series_run/$id", Fetch.XHR).parseAs<SeriesRunResponseDto>().seriesRun

    private suspend fun getSeries(id: String) = client.get("$apiUrl/series/$id", Fetch.XHR).parseAs<SeriesResponseDto>().series

    // null when the response code is one of nullOn
    private suspend inline fun <reified T> getOrNull(url: HttpUrl, vararg nullOn: Int): T? {
        val response = client.get(url, Fetch.XHR, ensureSuccess = false)
        if (response.isSuccessful) return response.parseAs()
        response.close()
        if (response.code in nullOn) return null
        throw HttpException(response.code)
    }

    companion object {
        private const val CHAPTER_PAGE_SIZE = 100
        private const val HIDE_PAID_PREF = "hide_paid"
    }
}
