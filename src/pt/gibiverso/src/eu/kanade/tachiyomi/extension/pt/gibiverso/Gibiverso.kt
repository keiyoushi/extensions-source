package eu.kanade.tachiyomi.extension.pt.gibiverso

import android.os.SystemClock
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.Cookie
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds

@Source
abstract class Gibiverso :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    override val supportsFilterFetching = true

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::sessionInterceptor)
        .addInterceptor(::errorInterceptor)
        // Page images are counted by the site's per-plan page caps instead
        .rateLimit(permits = 2, period = 1.seconds) { it.isSessionApi() && !it.isPageImage() }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage = MangasPage(landing().recentSeries.map { it.toSManga(baseUrl) }, false)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = searchUrl {
            if (query.isNotEmpty()) addQueryParameter("q", query)
            filters.firstInstanceOrNull<CategoryFilter>()?.value?.let { addQueryParameter("category", it) }
            filters.firstInstanceOrNull<GenreFilter>()?.value?.let { addQueryParameter("genero", it) }
            filters.firstInstanceOrNull<PublisherFilter>()?.value?.let { addQueryParameter("editora", it) }
            if (filters.firstInstanceOrNull<FollowingFilter>()?.state == true) addQueryParameter("seguindo", "1")
            // The series list is the same for any pageSize, which only sizes the unused issues list
            addQueryParameter("pageSize", "1")
        }
        val result = client.get(url, Fetch.XHR).parseAs<SearchDto>()
        return MangasPage(result.series.map { it.toSManga(baseUrl) }, false)
    }

    private fun searchUrl(params: HttpUrl.Builder.() -> Unit) = "$baseUrl/api/search".toHttpUrl().newBuilder().apply(params).build()

    private suspend fun landing() = client.get("$baseUrl/api/catalog/landing", Fetch.XHR).parseAs<LandingDto>()

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments.let { if (it.first() == "app") it.drop(1) else it }
        if (segments.size != 2) return null
        val seriesId = when (segments[0]) {
            "serie" -> segments[1]
            "edicao", "ler" -> client.get("$baseUrl/api/catalog/${segments[1]}/details", Fetch.XHR).parseAs<EditionDto>().seriesId
            else -> return null
        }
        if (seriesId.isNullOrEmpty()) return null
        return getMangaUpdate(SManga.create().apply { this.url = seriesId }, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override fun getMangaUrl(manga: SManga): String = if (manga.isNameSeries) {
        baseUrl + manga.url
    } else {
        "$baseUrl/app/serie/${manga.url}"
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        if (manga.isNameSeries) return nameSeriesUpdate(manga)
        val series = client.get("$baseUrl/api/series/${manga.url}", Fetch.XHR.from(getMangaUrl(manga))).parseAs<SeriesDto>()
        val showLocked = preferences.getBoolean(SHOW_LOCKED_PREF, false)
        return SMangaUpdate(
            series.toSManga(baseUrl),
            series.issues.filter { showLocked || !it.isLocked }.map { it.toSChapter() }.asReversed(),
        )
    }

    // Series without an id are the catalog filtered by series name
    private val SManga.isNameSeries get() = url.startsWith("/")

    private suspend fun nameSeriesUpdate(manga: SManga): SMangaUpdate {
        val name = getMangaUrl(manga).toHttpUrl().queryParameter("series")!!
        val issues = buildList {
            var page = 1
            do {
                val url = searchUrl {
                    addQueryParameter("series", name)
                    // The site's largest page
                    addQueryParameter("pageSize", "240")
                    addQueryParameter("page", page.toString())
                }
                val result = client.get(url, Fetch.XHR.from(getMangaUrl(manga))).parseAs<SeriesIssuesDto>()
                addAll(result.issues)
                page++
            } while (size < result.issuesTotal && result.issues.isNotEmpty())
            // The name also matches editions of series with an id
        }.filter { it.seriesId.isEmpty() }
        return SMangaUpdate(
            issues.firstOrNull()?.toSManga(manga.url, name, baseUrl) ?: manga,
            issues.map { it.toSChapter() }.asReversed(),
        )
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/app/ler/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val pages = client.get("$baseUrl/api/catalog/${chapter.url}/pages", Fetch.XHR.from(getChapterUrl(chapter))).parseAs<PagesDto>()
        return List(pages.count) { index ->
            Page(index, imageUrl = "$baseUrl/api/catalog/${chapter.url}/pages/${index + 1}")
        }
    }

    override suspend fun fetchFilterData(): JsonElement = coroutineScope {
        val landing = async { landing() }
        val all = async { client.get(searchUrl { addQueryParameter("pageSize", "1") }, Fetch.XHR).parseAs<FacetsResultDto>() }
        val categories = landing.await().categories
        // The site lists genres per category only
        val genres = categories.map { category ->
            async {
                val url = searchUrl {
                    addQueryParameter("category", category.slug)
                    addQueryParameter("pageSize", "1")
                }
                client.get(url, Fetch.XHR).parseAs<FacetsResultDto>().facets.genres
            }
        }.awaitAll().flatten()
        FilterData(
            categories = categories.map { it.name to it.slug },
            genres = genres.map { it.name }.distinct().sorted(),
            publishers = all.await().facets.publishers.map { it.name },
        ).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filterData = data?.parseAs<FilterData>() ?: return FilterList(FollowingFilter())
        return FilterList(
            CategoryFilter(filterData.categories),
            GenreFilter(filterData.genres.map { it to it }),
            PublisherFilter(filterData.publishers.map { it to it }),
            FollowingFilter(),
        )
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = SHOW_LOCKED_PREF
            title = "Mostrar capítulos bloqueados"
            summary = "Lista os capítulos fora do seu plano, marcados como bloqueados."
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    private val sessionMutex = Mutex()

    // elapsedRealtime keeps counting while the phone sleeps
    private var lastRenewal: Long? = null

    // Clerk session tokens last 60 s; the site's clerk-js renews them into the same cookies
    private fun sessionInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.isSessionApi()) return chain.proceed(request)
        if (sessionStale()) {
            try {
                runBlocking { renewSession() }
            } catch (e: Exception) {
                throw e as? IOException ?: IOException(e.message, e)
            }
        }
        return chain.proceed(request)
    }

    private fun sessionStale() = lastRenewal.let { it == null || SystemClock.elapsedRealtime() - it > RENEW_AFTER.inWholeMilliseconds }

    private suspend fun renewSession() = sessionMutex.withLock {
        if (!sessionStale()) return@withLock
        val siteUrl = baseUrl.toHttpUrl()
        val sessions = client.cookieJar.loadForRequest(siteUrl).filter { it.name == "__session" || it.name.startsWith("__session_") }
        val token = sessions.firstOrNull()?.value ?: throw IOException(LOGIN_MESSAGE)
        val sid = Base64.UrlSafe.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(token.split('.')[1]).decodeToString().parseAs<JwtDto>().sid
        val tokenUrl = "https://clerk.${siteUrl.host}/v1/client/sessions/$sid/tokens"
        val body = FormBody.Builder().add("organization_id", "").build()
        val response = client.post(tokenUrl, Fetch.XHR.from(baseUrl), body, ensureSuccess = false)
        if (response.code == 401 || response.code == 404) {
            response.close()
            throw IOException(LOGIN_MESSAGE)
        }
        if (!response.isSuccessful) {
            response.close()
            throw IOException("HTTP ${response.code}")
        }
        val jwt = response.parseAs<TokenDto>().jwt
        // clerk-js keeps the cookie for a year and renews its value
        val expires = (Clock.System.now() + 365.days).toEpochMilliseconds()
        client.cookieJar.saveFromResponse(
            siteUrl,
            sessions.map { cookie ->
                Cookie.Builder()
                    .name(cookie.name)
                    .value(jwt)
                    .hostOnlyDomain(siteUrl.host)
                    .path("/")
                    .expiresAt(expires)
                    .secure()
                    .build()
            },
        )
        lastRenewal = SystemClock.elapsedRealtime()
    }

    // Covers are public
    private fun HttpUrl.isSessionApi() = host == baseUrl.toHttpUrl().host &&
        pathSegments.first() == "api" &&
        pathSegments.getOrNull(1) != "comic-covers"

    private fun HttpUrl.isPageImage() = pathSegments.size == 5 && pathSegments[3] == "pages"

    private fun errorInterceptor(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (!response.request.url.isSessionApi() || response.header("Content-Type")?.startsWith("application/json") != true) return response
        val message = when (response.code) {
            401 -> LOGIN_MESSAGE
            403 -> response.error() ?: return response
            429 -> response.error() ?: "Limite de leitura do seu plano atingido. Tente novamente mais tarde."
            else -> return response
        }
        response.close()
        throw IOException(message)
    }

    private fun Response.error() = peekBody(Long.MAX_VALUE).byteStream().parseAs<ErrorDto>().error

    companion object {
        private const val SHOW_LOCKED_PREF = "show_locked_chapters"
        private const val LOGIN_MESSAGE = "Faça login pela WebView"
        private val RENEW_AFTER = 45.seconds
    }
}
