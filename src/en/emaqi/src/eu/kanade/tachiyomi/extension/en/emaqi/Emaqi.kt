package eu.kanade.tachiyomi.extension.en.emaqi

import android.text.InputType
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.graphQLBody
import keiyoushi.utils.int
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseGraphQLAs
import keiyoushi.utils.string
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours

@Source
abstract class Emaqi :
    KeiSource(),
    ConfigurableSource {
    private val domain get() = baseUrl.toHttpUrl().host
    private val apiUrl get() = "https://api.$domain/graphql"
    private val preferences by getPreferencesLazy()
    private val tokenMutex = Mutex()
    private val keyPair by lazy {
        KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    }

    private var cursor: String? = null
    private var loginFailed: Boolean = false

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(ImageInterceptor())

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        if (page == 1) cursor = null
        return client.post(
            url = apiUrl,
            headers = apiHeaders(),
            fetch = Fetch.XHR,
            body = graphQLBody(
                query = SERIES_QUERY,
                operationName = "FetchHomeSection",
                variables = SeriesVariables("this-week-s-bestsellers", cursor),
            ),
        ).toMangasPage()
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        if (page == 1) cursor = null
        return client.post(
            url = apiUrl,
            headers = apiHeaders(),
            fetch = Fetch.XHR,
            body = graphQLBody(
                query = SERIES_QUERY,
                operationName = "FetchHomeSection",
                variables = SeriesVariables("hot-release", cursor),
            ),
        ).toMangasPage()
    }

    private fun Response.toMangasPage(): MangasPage {
        val result = this.parseGraphQLAs<SeriesResponse>().homeSection.mangaConn
        cursor = result.pageInfo.endCursor
        val mangas = result.edges.map { it.node.comic.toSManga() }
        val hasNextPage = result.pageInfo.hasNextPage
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genres = filters.firstInstanceOrNull<GenreFilter>()?.checked.orEmpty()
        val mode = filters.firstInstanceOrNull<GenreModeFilter>()?.isOr
        val tagSlugGroups = if (mode == true) listOf(TagGroup(genres)) else genres.map { TagGroup(listOf(it)) }
        val result = client.post(
            url = apiUrl,
            headers = apiHeaders(),
            fetch = Fetch.XHR,
            body = graphQLBody(
                query = SEARCH_QUERY,
                operationName = "SearchResultComics",
                variables = SearchVariables(
                    SearchInput(
                        keyword = query,
                        tagSlugGroups = tagSlugGroups,
                        page = page,
                        limit = SEARCH_LIMIT,
                    ),
                ),
            ),
        ).parseGraphQLAs<SearchResponse>().searchComics
        return MangasPage(result.comics.map { it.toSManga() }, result.hasNextPage)
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        GenreFilter(),
        GenreModeFilter(),
    )

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != domain) return null
        val slug = url.pathSegments.getOrNull(1) ?: return null
        val comicSlug = when (url.pathSegments[0]) {
            "manga" -> slug
            // A volume opens at <series>-vol-<number>
            "reader" -> slug.substringBeforeLast("-vol-")
            else -> return null
        }
        return client.post(
            url = apiUrl,
            headers = apiHeaders(),
            fetch = Fetch.XHR,
            body = graphQLBody(
                query = COMIC_BY_SLUG_QUERY,
                operationName = "FetchComicBySlug",
                variables = ComicBySlugVariables(comicSlug),
            ),
        ).parseGraphQLAs<ComicBySlugResponse>().comic?.toSManga()?.apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.memo["slug"]!!.string}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val result = client.post(
            url = apiUrl,
            headers = apiHeaders(),
            fetch = Fetch.XHR,
            body = graphQLBody(
                query = COMIC_QUERY,
                operationName = "FetchComicData",
                variables = DetailsVariables(manga.comicId()),
            ),
        ).parseGraphQLAs<ComicDataResponse>()
        val comic = result.comicVolumes.comic

        val hideLocked = preferences.getBoolean(HIDE_LOCKED_PREF_KEY, false)
        val chapterList = result.chapters
            .filter { !hideLocked || !it.isLocked }
            .map { it.toSChapter(comic.slug) }
            .reversed()

        val volumeList = result.comicVolumes.volumes
            .filter { !hideLocked || !it.isLocked }
            .map { it.toSChapter(comic.slug) }
            .reversed()

        return SMangaUpdate(
            comic.toSManga(),
            chapterList + volumeList,
        )
    }

    // Older entries are stored as <id>#<slug>
    private fun SManga.comicId() = url.substringBefore("#")

    override val supportsRelatedMangas get() = true

    // "Fans Like You Read" and "You May Also Like"
    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.post(
        url = apiUrl,
        headers = apiHeaders(),
        fetch = Fetch.XHR,
        body = graphQLBody(
            query = RELATED_QUERY,
            operationName = "FetchReaderEndSections",
            variables = DetailsVariables(manga.comicId()),
        ),
    ).parseGraphQLAs<RelatedResponse>().readerEndSections
        .flatMap { it.items.orEmpty() }
        .mapNotNull { it.manga?.comic?.toSManga() }
        .distinctBy { it.url }

    // Volume: https://emaqi.com/reader/isekai-territory-reform-starting-public-works-with-earth-magic-vol-1
    // OneShot: https://emaqi.com/reader/the-tracks-we-left
    // Chapter: https://emaqi.com/reader/dealing-with-mikadono-sisters-is-a-breeze?type=chapter&chapter=1
    override fun getChapterUrl(chapter: SChapter): String {
        val slug = chapter.memo["slug"]!!.string
        if (chapter.memo["type"]!!.string == "volume") return "$baseUrl/reader/$slug"
        return "$baseUrl/reader/$slug?type=chapter&chapter=${chapter.url}"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val comicId = chapter.memo["comicId"]!!.string
        val body = if (chapter.memo["type"]!!.string == "volume") {
            graphQLBody(
                query = VOLUME_QUERY,
                operationName = "FetchMangaContents",
                variables = VolumeViewerVariables(comicId, chapter.memo["volumeNumber"]!!.int),
            )
        } else {
            graphQLBody(
                query = CHAPTER_QUERY,
                operationName = "FetchChapterContents",
                variables = ChapterViewerVariables(comicId, chapter.url.toInt()),
            )
        }

        val contentHeaders = apiHeaders().newBuilder()
            .set("X-Hash", Base64.encode(keyPair.public.encoded))
            .build()

        val contents = client.post(apiUrl, contentHeaders, Fetch.XHR, body).parseGraphQLAs<ViewerResponse>().chapter.contents
        if (contents == null || contents.pages.isEmpty()) {
            if (loginFailed) throw IOException("Invalid E-Mail or Password")
            if (contentHeaders["Authorization"] == null) throw IOException("Enter your credentials in Settings to read purchased chapters")
            return emptyList()
        }

        val key = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding").run {
            init(Cipher.DECRYPT_MODE, keyPair.private, OAEP_PARAMS)
            doFinal(Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(contents.hash))
        }.toHexString()

        return contents.pages.mapIndexed { i, page ->
            Page(i, imageUrl = "${page.url}#$key")
        }
    }

    private suspend fun apiHeaders(): Headers {
        val token = getToken() ?: return headers
        return headersBuilder()
            .set("Authorization", "Bearer $token")
            .build()
    }

    private suspend fun getToken(): String? = tokenMutex.withLock {
        if (loginFailed) return null
        if (Clock.System.now().toEpochMilliseconds() < preferences.getLong(EXPIRES, 0L)) return preferences.getString(TOKEN, null)

        val refreshToken = preferences.getString(REFRESH, "")!!
        val tokens = refreshToken.takeIf { it.isNotEmpty() }?.let { refresh(it) }
            ?: login()
            ?: return null

        preferences.edit()
            .putString(TOKEN, tokens.idToken)
            .putString(REFRESH, tokens.refreshToken)
            .putLong(EXPIRES, (Clock.System.now() + 1.hours).toEpochMilliseconds())
            .apply()
        tokens.idToken
    }

    private suspend fun login(): LoginResponse? {
        val email = preferences.getString(EMAIL_PREF_KEY, "")!!
        val password = preferences.getString(PASSWORD_PREF_KEY, "")!!
        if (email.isEmpty() || password.isEmpty()) return null
        val url = "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword".toHttpUrl().newBuilder()
            .addQueryParameter("key", LOGIN_KEY)
            .build()

        return try {
            client.post(url, Fetch.XHR, LoginRequestBody(email, password, true).toJsonRequestBody()).parseAs<LoginResponse>()
        } catch (_: HttpException) {
            loginFailed = true
            null
        }
    }

    private suspend fun refresh(refreshToken: String): LoginResponse? {
        val url = "https://securetoken.googleapis.com/v1/token".toHttpUrl().newBuilder()
            .addQueryParameter("key", LOGIN_KEY)
            .build()

        return try {
            client.post(url, Fetch.XHR, RefreshRequestBody("refresh_token", refreshToken).toJsonRequestBody()).parseAs<LoginResponse>()
        } catch (_: HttpException) {
            null
        }
    }

    private fun clearTokens() {
        loginFailed = false
        preferences.edit()
            .remove(TOKEN)
            .remove(REFRESH)
            .remove(EXPIRES)
            .apply()
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = HIDE_LOCKED_PREF_KEY
            title = "Hide Locked Chapters"
            setDefaultValue(false)
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = EMAIL_PREF_KEY
            title = "E-Mail"
            setOnBindEditTextListener {
                it.inputType = InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            }
            setOnPreferenceChangeListener { _, _ ->
                clearTokens()
                true
            }
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = PASSWORD_PREF_KEY
            title = "Password"
            setOnBindEditTextListener {
                it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            setOnPreferenceChangeListener { _, _ ->
                clearTokens()
                true
            }
        }.also(screen::addPreference)
    }

    companion object {
        private const val HIDE_LOCKED_PREF_KEY = "hide_locked"
        private const val EMAIL_PREF_KEY = "email_pref"
        private const val PASSWORD_PREF_KEY = "password_pref"
        private const val TOKEN = "token"
        private const val REFRESH = "refresh"
        private const val EXPIRES = "expires"
        private const val LOGIN_KEY = "AIzaSyC6NaQ5vOOartIGTPJHGgSP1OBjpSNKrZo"
        private const val SEARCH_LIMIT = 40
        private val OAEP_PARAMS = OAEPParameterSpec(
            "SHA-256",
            "MGF1",
            MGF1ParameterSpec.SHA256,
            PSource.PSpecified.DEFAULT,
        )
    }
}
