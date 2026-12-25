package eu.kanade.tachiyomi.extension.all.pratilipicomics

import android.text.InputType
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.call
import keiyoushi.network.get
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

@Source
abstract class PratilipiComics :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    private val apiLang: String
        get() = when (lang) {
            "hi" -> "HINDI"
            "en" -> "ENGLISH"
            "mr" -> "MARATHI"
            "ta" -> "TAMIL"
            "te" -> "TELUGU"
            "gu" -> "GUJARATI"
            "bn" -> "BENGALI"
            "kn" -> "KANNADA"
            "ml" -> "MALAYALAM"
            else -> "HINDI"
        }

    override val supportsLatest: Boolean
        get() = lang in LATEST_LANGS

    private var cachedToken: String? = null
    private val tokenMutex = Mutex()

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchList(listName = "comic-for-you", page = page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = fetchList(listName = "comic-recently-updated", page = page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            val offset = (page - 1) * PAGE_SIZE
            val url = "$COMICS_API/comic-backend/v1.0/web/search".toHttpUrl().newBuilder()
                .addQueryParameter("query", trimmed)
                .addQueryParameter("language", apiLang)
                .addQueryParameter("offset", offset.toString())
                .addQueryParameter("limit", PAGE_SIZE.toString())
                .build()
            val hits = getWithAuth(url).parseAs<SearchResponseDto>().hits
                ?: return MangasPage(emptyList(), hasNextPage = false)
            val mangas = hits.data.mapNotNull { it.toSManga() }
            return MangasPage(mangas, hasNextPage = !hits.nextSegment.isNullOrEmpty())
        }
        val listName = filters.firstInstanceOrNull<ListFilter>()?.toListName() ?: "comic-for-you"
        return fetchList(listName = listName, page = page)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        if (segments.firstOrNull() != "comic-series") return null
        val slugOrId = segments.getOrNull(1)?.substringAfterLast("-")?.takeIf(String::isNotEmpty)
            ?: return null
        val details = if (slugOrId.all(Char::isDigit)) {
            fetchSeriesDetails(id = slugOrId, slug = null)
        } else {
            fetchSeriesDetails(id = null, slug = slugOrId)
        }
        return details.apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/comic-series/${manga.url}?language=$apiLang"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/comic-episode/${chapter.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) fetchSeriesDetails(id = manga.url, slug = null) else manga },
        chapters = { if (fetchChapters) fetchChapterList(manga.url) else chapters },
    )

    private suspend fun fetchSeriesDetails(id: String?, slug: String?): SManga {
        val url = "$COMICS_API/series/v1.2".toHttpUrl().newBuilder().apply {
            if (id != null) addQueryParameter("id", id)
            if (slug != null) addQueryParameter("slug", slug)
        }.build()
        return getWithAuth(url).parseAs<SeriesResponseDto>().data.toSManga()
    }

    private suspend fun fetchChapterList(seriesId: String): List<SChapter> {
        val all = mutableListOf<EpisodeWrapperDto>()
        var offset = 0
        while (true) {
            val url = "$COMICS_API/pratilipis/v2.4".toHttpUrl().newBuilder()
                .addQueryParameter("seriesId", seriesId)
                .addQueryParameter("state", "PUBLISHED")
                .addQueryParameter("offset", offset.toString())
                .addQueryParameter("limit", CHAPTER_PAGE_SIZE.toString())
                .build()
            val body = getWithAuth(url).parseAs<EpisodeListResponseDto>()
            if (body.data.isEmpty()) break
            all += body.data
            if (body.nextSegment.isNullOrEmpty() || body.data.size < CHAPTER_PAGE_SIZE) break
            offset += body.data.size
        }
        return mapPublishedEpisodesToChapters(all, hasUserSession = hasUserCredentialsOrSession())
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val userToken = resolveActiveUserToken()
        val data = if (userToken != null) {
            val url = "$COMICS_API/comics/init/v3.0/episode-for-reader".toHttpUrl().newBuilder()
                .addQueryParameter("id", chapter.url)
                .addQueryParameter("language", apiLang)
                .build()
            val response = client.get(url, appAuthHeaders(userToken), Fetch.XHR, ensureSuccess = false)
            if (response.code == 401 || response.code == 403) {
                val code = response.code
                response.close()
                if (code == 401 && userAccessToken() == null) {
                    clearEmailSession()
                }
                throw IOException("Account access denied (HTTP $code). Verify your Pratilipi login and episode entitlement.")
            }
            if (!response.isSuccessful) {
                val code = response.code
                response.close()
                throw eu.kanade.tachiyomi.network.HttpException(code)
            }
            response.parseAs<EpisodeWebResponseDto>().data
        } else {
            val url = "$COMICS_API/comic-backend/v1.0/episode-for-web".toHttpUrl().newBuilder()
                .addQueryParameter("id", chapter.url)
                .build()
            val response = getWithAuth(url, throwOnRestricted = true)
            response.parseAs<EpisodeWebResponseDto>().data
        }
        return extractImageUrls(data).mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        fun tokenSummary(value: String?) = if (value.isNullOrBlank()) {
            "Not set (guest web mode: first 3 episodes)"
        } else {
            "Configured (Android reader mode)"
        }

        fun emailSummary(value: String?) = value?.takeIf(String::isNotBlank) ?: "Not set"
        fun passwordSummary(value: String?) = if (value.isNullOrBlank()) "Not set" else "••••••••"
        fun sessionSummary() = when {
            userAccessToken() != null -> "Signed in (manual token)"
            storedEmailSessionToken() != null -> "Signed in (account session)"
            else -> "Guest mode (first 3 episodes on web)"
        }

        val sessionStatusPref = Preference(screen.context).apply {
            key = PREF_SESSION_STATUS
            title = "Session status"
            summary = sessionSummary()
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = PREF_EMAIL
            title = "Email"
            dialogTitle = "Pratilipi Email"
            summary = emailSummary(preferences.getString(PREF_EMAIL, null))
            setOnBindEditTextListener {
                it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            }
            setOnPreferenceChangeListener { _, newValue ->
                val value = (newValue as? String)?.trim().orEmpty()
                summary = emailSummary(value)
                clearEmailSession()
                sessionStatusPref.summary = sessionSummary()
                true
            }
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = PREF_PASSWORD
            title = "Password"
            dialogTitle = "Pratilipi Password"
            summary = passwordSummary(preferences.getString(PREF_PASSWORD, null))
            setOnBindEditTextListener {
                it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            setOnPreferenceChangeListener { _, newValue ->
                summary = passwordSummary(newValue as? String)
                clearEmailSession()
                sessionStatusPref.summary = sessionSummary()
                true
            }
        }.also(screen::addPreference)

        Preference(screen.context).apply {
            key = PREF_LOGOUT
            title = "Log out"
            summary = "Clear saved session and return to guest mode"
            setOnPreferenceClickListener {
                preferences.edit()
                    .remove(PREF_USER_ACCESS_TOKEN)
                    .remove(PREF_SESSION_TOKEN)
                    .remove(PREF_PASSWORD)
                    .apply()
                sessionStatusPref.summary = sessionSummary()
                true
            }
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = PREF_USER_ACCESS_TOKEN
            title = "Pratilipi Access Token (optional)"
            dialogTitle = "Pratilipi Access Token"
            dialogMessage = "Sign in at english.pratilipi.com (or hindi.pratilipi.com), open DevTools → Storage/Application → Cookies, and copy the access_token cookie value. Leave blank to use email/password login or guest web mode (first 3 episodes)."
            summary = tokenSummary(preferences.getString(PREF_USER_ACCESS_TOKEN, null))
            setOnBindEditTextListener {
                it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            setOnPreferenceChangeListener { _, newValue ->
                summary = tokenSummary(newValue as? String)
                sessionStatusPref.summary = sessionSummary()
                true
            }
        }.also(screen::addPreference)
    }

    override fun getFilterList(data: kotlinx.serialization.json.JsonElement?) = FilterList(
        ListFilter(supportsLatest),
    )

    private suspend fun fetchList(listName: String, page: Int): MangasPage {
        val offset = (page - 1) * PAGE_SIZE
        val url = "$COMICS_API/list/v2.0".toHttpUrl().newBuilder()
            .addQueryParameter("listName", listName)
            .addQueryParameter("content", "list")
            .addQueryParameter("type", "TOP")
            .addQueryParameter("language", apiLang)
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .build()
        val body = getWithAuth(url).parseAs<ComicListResponseDto>().pratilipi
            ?: return MangasPage(emptyList(), hasNextPage = false)
        val mangas = body.data.mapNotNull { it.toSManga() }
        return MangasPage(mangas, hasNextPage = !body.nextSegment.isNullOrEmpty())
    }

    private suspend fun getWithAuth(url: HttpUrl, throwOnRestricted: Boolean = false): Response {
        val userToken = resolveActiveUserToken()
        if (userToken != null) {
            val response = client.get(url, appAuthHeaders(userToken), Fetch.XHR, ensureSuccess = false)
            if (!response.isSuccessful) {
                val code = response.code
                response.close()
                if (code == 401 && userAccessToken() == null) {
                    clearEmailSession()
                }
                if (throwOnRestricted && (code == 401 || code == 403)) {
                    throw IOException("Episode access denied (HTTP $code).")
                }
                throw eu.kanade.tachiyomi.network.HttpException(code)
            }
            return response
        }

        var token = getOrFetchToken(forceRefresh = false)
        val response = client.get(url, authHeaders(token), Fetch.XHR, ensureSuccess = false)
        if (response.code == 401) {
            response.close()
            if (throwOnRestricted) {
                throw IOException("Episode requires an authenticated Pratilipi account (HTTP 401).")
            }
            token = getOrFetchToken(forceRefresh = true)
            return client.get(url, authHeaders(token), Fetch.XHR)
        }
        if (!response.isSuccessful) {
            val code = response.code
            response.close()
            throw eu.kanade.tachiyomi.network.HttpException(code)
        }
        return response
    }

    private fun userAccessToken(): String? = preferences.getString(PREF_USER_ACCESS_TOKEN, null)?.trim()?.takeIf(String::isNotEmpty)

    private fun storedEmailSessionToken(): String? = preferences.getString(PREF_SESSION_TOKEN, null)?.trim()?.takeIf(String::isNotEmpty)

    private fun emailCredential(): String? = preferences.getString(PREF_EMAIL, null)?.trim()?.takeIf(String::isNotEmpty)

    private fun passwordCredential(): String? = preferences.getString(PREF_PASSWORD, null)?.takeIf(String::isNotEmpty)

    private fun hasUserCredentialsOrSession(): Boolean = userAccessToken() != null || storedEmailSessionToken() != null ||
        (emailCredential() != null && passwordCredential() != null)

    private fun clearEmailSession() {
        preferences.edit().remove(PREF_SESSION_TOKEN).apply()
    }

    private suspend fun resolveActiveUserToken(): String? {
        userAccessToken()?.let { return it }
        storedEmailSessionToken()?.let { return it }
        val email = emailCredential() ?: return null
        val password = passwordCredential() ?: return null
        return loginWithEmail(email, password)
    }

    private suspend fun loginWithEmail(email: String, password: String): String = tokenMutex.withLock {
        storedEmailSessionToken()?.let { return@withLock it }
        val guestToken = client.get(ACCESS_TOKEN_URL, headers, Fetch.XHR).parseAs<AccessTokenDto>().accessToken
        val body = FormBody.Builder()
            .add("email", email)
            .add("password", password)
            .build()
        val request = Request.Builder()
            .url(LOGIN_URL)
            .headers(headers)
            .header("AccessToken", guestToken)
            .post(body)
            .build()
        client.call(request, ensureSuccess = false).use { response ->
            val parsed = if (response.header("Content-Type")?.contains("json", ignoreCase = true) == true) {
                response.parseAs<LoginResponseDto>()
            } else {
                null
            }
            if (!response.isSuccessful) {
                throw IOException(extractLoginErrorMessage(parsed, response.code))
            }
            val token = resolveAuthenticatedToken(parsed, response.header("token"), guestToken)
            preferences.edit().putString(PREF_SESSION_TOKEN, token).apply()
            token
        }
    }

    private suspend fun getOrFetchToken(forceRefresh: Boolean): String = tokenMutex.withLock {
        if (!forceRefresh) {
            cachedToken?.let { return@withLock it }
        }
        val token = client.get(ACCESS_TOKEN_URL, headers, Fetch.XHR).parseAs<AccessTokenDto>().accessToken
        cachedToken = token
        token
    }

    private fun authHeaders(token: String): Headers = headers.newBuilder()
        .set("access-token", token)
        .build()

    private fun appAuthHeaders(token: String): Headers = headers.newBuilder()
        .set("AndroidVersionCode", APP_VERSION_CODE)
        .set("AndroidVersionName", APP_VERSION_NAME)
        .set("User-Agent", APP_USER_AGENT)
        .set("language", apiLang)
        .set("accessToken", token)
        .set("Access-Token", token)
        .build()

    companion object {
        private const val COMICS_API = "https://prod.pratilipicomics.com"
        private const val ACCESS_TOKEN_URL = "https://prod.pratilipi.com/api/user/accesstoken"
        private const val LOGIN_URL = "https://prod.pratilipi.com/user/login"
        private const val PREF_SESSION_STATUS = "pratilipi_session_status"
        private const val PREF_EMAIL = "pratilipi_email"
        private const val PREF_PASSWORD = "pratilipi_password"
        private const val PREF_SESSION_TOKEN = "pratilipi_session_token"
        private const val PREF_LOGOUT = "pratilipi_logout"
        private const val PREF_USER_ACCESS_TOKEN = "pratilipi_user_access_token"
        private const val APP_VERSION_CODE = "449"
        private const val APP_VERSION_NAME = "4.35.1"
        private const val APP_USER_AGENT = "PratilipiComics/android/4.35.1 449"
        private const val PAGE_SIZE = 24
        private const val CHAPTER_PAGE_SIZE = 100
        private val LATEST_LANGS = setOf("hi", "en", "te")
    }
}
