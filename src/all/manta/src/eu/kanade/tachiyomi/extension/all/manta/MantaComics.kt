package eu.kanade.tachiyomi.extension.all.manta

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.i18n.Intl
import keiyoushi.lib.textinterceptor.TextInterceptor
import keiyoushi.lib.textinterceptor.TextInterceptorHelper
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstance
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@Source
abstract class MantaComics :
    KeiSource(),
    ConfigurableSource {
    private val siteUrl get() = "https://" + baseUrl.toHttpUrl().host

    private val preferences by getPreferencesLazy()

    private val intl = Intl(
        language = lang,
        baseLanguage = "en",
        availableLanguages = setOf("en", "es"),
        classLoader = this::class.java.classLoader!!,
    )

    override val supportsLatest = false

    override val supportsRelatedMangas = true

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(TextInterceptor())
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = searchSeries("cat", "New")

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = if (query.isNotEmpty()) {
        searchSeries("q", query)
    } else {
        searchSeries("tagId", filters.firstInstance<CategoryFilter>().tagId)
    }

    private suspend fun searchSeries(key: String, value: String): MangasPage {
        val url = apiUrl("manta/v1/search/series").addQueryParameter(key, value).build()
        val series = client.get(url, Fetch.XHR).parseAs<MantaResponse<List<SeriesEntry>>>().data
        return MangasPage(series.map { it.toSManga(lang) }, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val host = baseUrl.toHttpUrl().host
        if (url.host != host && url.host != "www.$host") return null

        val segments = url.pathSegments
        val seriesIndex = segments.indexOf("series")
        if (seriesIndex == -1) return null
        val id = url.queryParameter("seriesId") ?: segments.getOrNull(seriesIndex + 1) ?: return null

        return fetchSeries(id).toSManga(lang)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val series = fetchSeries(manga.url)
        val showLocked = preferences.getBoolean(PREF_SHOW_LOCKED, true)
        val chapterList = series.episodes
            .filter { showLocked || !it.isLocked }
            .map { it.toSChapter(intl["episode"]) }
            .reversed()

        return SMangaUpdate(series.toSManga(lang), chapterList)
    }

    private suspend fun fetchSeries(id: String): SeriesDetails = client.get(apiUrl("front/v1/series/$id").build(), authHeaders(), Fetch.XHR)
        .parseAs<MantaResponse<SeriesDetails>>().data

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(apiUrl("front/v1/series/${manga.url}").build(), Fetch.XHR)
        .parseAs<MantaResponse<RelatedSeries>>().data
        .relatedSeriesList.map { it.toSManga(lang) }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val images = client.get(apiUrl("front/v1/episodes/${chapter.url}").build(), authHeaders(), Fetch.XHR)
            .parseAs<MantaResponse<EpisodeImages>>().data.cutImages
            .map { it.downloadUrl }
        // Locked chapters return the preview images followed by "just-black.jpg" placeholders
        val previewImages = images.filterNot { it.contains(BLACK_IMAGE_MARKER) }
        val pages = previewImages.mapIndexed { index, url -> Page(index, imageUrl = url) }
        if (previewImages.size == images.size) return pages

        val previewEnd = TextInterceptorHelper.createUrl(intl["preview_end_title"], intl["preview_end_text"])
        return pages + Page(pages.size, imageUrl = previewEnd)
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHOW_LOCKED
            title = intl["show_locked_title"]
            summary = intl["show_locked_summary"]
            setDefaultValue(true)
        }.also(screen::addPreference)
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        Filter.Header(intl["filters_ignored"]),
        Filter.Separator(),
        CategoryFilter(intl["category"], CategoryFilter.options(lang)),
    )

    private val tokenMutex = Mutex()

    private var accessToken: AccessToken? = null

    // token is null when the login cookie was refused
    private class AccessToken(val loginCookie: String, val token: String?, val expiresAt: Instant)

    // The WebView login sets a long-lived "token" cookie that the site trades for a short-lived bearer token
    private suspend fun authHeaders(): Headers {
        val token = accessToken() ?: return headers
        return headersBuilder().set("Authorization", "Bearer $token").build()
    }

    private suspend fun accessToken(): String? = tokenMutex.withLock {
        val loginCookie = loginCookie() ?: return null
        accessToken?.takeIf { it.loginCookie == loginCookie && it.expiresAt > Clock.System.now() + 1.minutes }
            ?.let { return it.token }

        client.get("$siteUrl/manta/v1/login", Fetch.XHR, ensureSuccess = false).use { response ->
            if (response.code == 401) {
                accessToken = AccessToken(loginCookie, null, Instant.DISTANT_FUTURE)
                return null
            }
            if (!response.isSuccessful) throw HttpException(response.code)
            val token = response.parseAs<MantaResponse<Token>>().data.token
            val claims = Base64.UrlSafe.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(token.split('.')[1]).decodeToString().parseAs<TokenClaims>()
            // The login cookie is renewed on every exchange
            accessToken = AccessToken(loginCookie()!!, token, Instant.fromEpochSeconds(claims.exp))
            token
        }
    }

    private fun loginCookie() = client.cookieJar.loadForRequest(siteUrl.toHttpUrl())
        .firstOrNull { it.name == "token" }?.value

    private fun apiUrl(path: String) = "$siteUrl/$path".toHttpUrl().newBuilder()
        .addQueryParameter("lang", lang)

    override fun getMangaUrl(manga: SManga) = "$baseUrl/series/${manga.url}"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/episodes/${chapter.url}"

    companion object {
        private const val PREF_SHOW_LOCKED = "show_locked_chapters"
        private const val BLACK_IMAGE_MARKER = "just-black.jpg"
    }
}
