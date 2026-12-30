package eu.kanade.tachiyomi.extension.en.coolmic

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.addCookie
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@Source
abstract class Coolmic :
    KeiSource(),
    ConfigurableSource {
    private val domain get() = baseUrl.toHttpUrl().host
    private val apiUrl get() = "$baseUrl/api/v1"
    private val cdnUrl get() = "https://en-img.$domain"
    private val preferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = apply {
        addCookie("is_mature" to "true")
        addInterceptor(::resignExpiredPage)
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter().apply { state = 3 }))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter().apply { state = 1 }))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val status = filters.firstInstanceOrNull<StatusFilter>()?.value
        val sort = filters.firstInstanceOrNull<SortFilter>()?.value

        val url = "$apiUrl/search_titles".toHttpUrl().newBuilder()
            .addQueryParameter("keyword", query)
            .addQueryParameter("page", page.toString())
            .addQueryParameter("per", SEARCH_SIZE.toString())
            .addQueryParameter("search_field", "all")
            .addQueryParameter("sort", sort)
            .apply {
                if (status != null) {
                    val (name, number) = status.split(":")
                    addQueryParameter("status_filters[0][field]", name)
                    addQueryParameter("status_filters[0][value]", number)
                }
            }.build()

        val result = client.get(url, Fetch.XHR).parseAs<SeriesResponse>()
        val mangas = result.results.map { it.toSManga(cdnUrl) }
        val hasNextPage = page * SEARCH_SIZE < result.total
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != domain || url.pathSegments.firstOrNull() != "titles") return null
        val id = url.pathSegments.getOrNull(1)?.toIntOrNull()?.toString() ?: return null
        return fetchTitlePage(id).title.toSManga(id).apply { initialized = true }
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        SortFilter(),
        StatusFilter(),
    )

    override fun getMangaUrl(manga: SManga): String = titleUrl(manga.url)

    private fun titleUrl(titleId: String) = "$baseUrl/titles/$titleId"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val result = fetchTitlePage(manga.url)

        val hideLocked = preferences.getBoolean(HIDE_LOCKED_PREF_KEY, false)
        val updatedChapters = result.episodes
            .filter { !hideLocked || !it.isLocked }
            .map { it.toSChapter() }
            .reversed()

        return SMangaUpdate(result.title.toSManga(manga.url), updatedChapters)
    }

    private suspend fun fetchTitlePage(titleId: String): DetailsResponse = client.get(titleUrl(titleId), Fetch.DOCUMENT).asJsoup()
        .selectFirst("title-page")!!
        .attr(":page-objects")
        .parseAs()

    override fun getChapterUrl(chapter: SChapter): String = episodeUrl(chapter.url)

    private fun episodeUrl(episodeId: String) = "$baseUrl/episodes/$episodeId"

    override suspend fun getPageList(chapter: SChapter): List<Page> = fetchImageUrls(chapter.url).mapIndexed { index, url ->
        Page(index, imageUrl = url.newBuilder().fragment(chapter.url).build().toString())
    }

    private suspend fun fetchImageUrls(episodeId: String): List<HttpUrl> = client.get("$apiUrl/viewer/comic/episodes/$episodeId", Fetch.XHR.from(episodeUrl(episodeId)))
        .parseAs<ViewerResponse>()
        .imageData
        ?.map { it.path.toHttpUrl() }
        ?: throw Exception("Log in via WebView and purchase this chapter to read.")

    // Page links are signed for 20 minutes; the fragment holds the episode id
    private fun resignExpiredPage(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val episodeId = request.url.fragment ?: return chain.proceed(request)
        val response = chain.proceed(request)
        if (response.code != 403) return response
        response.close()

        val url = resignedPages(episodeId).firstOrNull { it.encodedPath == request.url.encodedPath }
            ?: throw IOException("Page not found in episode $episodeId")
        return chain.proceed(request.newBuilder().url(url).build())
    }

    // Last re-signed episode, so its other expired pages need no further request
    private var resigned: ResignedPages? = null

    @Synchronized
    private fun resignedPages(episodeId: String): List<HttpUrl> {
        val now = Clock.System.now()
        resigned?.let { if (it.episodeId == episodeId && now - it.fetchedAt < RESIGNED_TTL) return it.urls }
        val urls = try {
            runBlocking { fetchImageUrls(episodeId) }
        } catch (e: Exception) {
            throw e as? IOException ?: IOException(e.message, e)
        }
        resigned = ResignedPages(episodeId, now, urls)
        return urls
    }

    private class ResignedPages(val episodeId: String, val fetchedAt: Instant, val urls: List<HttpUrl>)

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = HIDE_LOCKED_PREF_KEY
            title = "Hide Locked Chapters"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        private const val HIDE_LOCKED_PREF_KEY = "hide_locked"
        private const val SEARCH_SIZE = 20
        private val RESIGNED_TTL = 15.minutes
    }
}
