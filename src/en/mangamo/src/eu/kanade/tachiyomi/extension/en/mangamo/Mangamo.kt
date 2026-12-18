package eu.kanade.tachiyomi.extension.en.mangamo

import android.content.SharedPreferences
import androidx.preference.EditTextPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.firestore.Firestore
import keiyoushi.firestore.FirestoreDocument
import keiyoushi.firestore.StructuredQueryBuilder
import keiyoushi.firestore.structuredQuery
import keiyoushi.network.Fetch
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

@Source
abstract class Mangamo :
    KeiSource(),
    ConfigurableSource {

    private val preferences: SharedPreferences by getPreferencesLazy()

    private val firestore = Firestore("mangamoapp1", client = { client }, headers = { headers })

    private val coinMangaPref
        get() = preferences.getStringSet(HIDE_COIN_MANGA_PREF, emptySet())!!
    private val exclusivesOnlyPref
        get() = preferences.getStringSet(EXCLUSIVES_ONLY_PREF, emptySet())!!

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val hideCoinManga = OPTION_IN_BROWSE in coinMangaPref
        val exclusivesOnly = OPTION_IN_BROWSE in exclusivesOnlyPref
        return getSeriesPage("popular $hideCoinManga $exclusivesOnly", page, { !(hideCoinManga && it.onlyTransactional == true) }) {
            val enabled = eq("enabled", true)
            where(if (exclusivesOnly) and(enabled, eq("onlyOnMangamo", true)) else enabled)
        }
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val hideCoinManga = OPTION_IN_BROWSE in coinMangaPref
        val exclusivesOnly = OPTION_IN_BROWSE in exclusivesOnlyPref
        // A filter next to orderBy needs a composite index the project doesn't have
        val predicate = { series: SeriesDto ->
            series.enabled == true &&
                !(hideCoinManga && series.onlyTransactional == true) &&
                !(exclusivesOnly && series.onlyOnMangamo != true)
        }
        return getSeriesPage("latest $hideCoinManga $exclusivesOnly", page, predicate) {
            orderBy("updatedAt", descending = true)
        }
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val hideCoinManga = OPTION_IN_SEARCH in coinMangaPref
        val exclusivesOnly = OPTION_IN_SEARCH in exclusivesOnlyPref
        val prefix = query.lowercase()
        // Further filters need a composite index the project doesn't have
        val predicate = { series: SeriesDto ->
            !(hideCoinManga && series.onlyTransactional == true) &&
                !(exclusivesOnly && series.onlyOnMangamo != true)
        }
        return getSeriesPage("search $hideCoinManga $exclusivesOnly $prefix", page, predicate) {
            where(and(eq("enabled", true), ge("name_lowercase", prefix), le("name_lowercase", prefix + "\uf8ff")))
        }
    }

    // Next start offset per listing; without one, page N starts where it would if no page skipped entries
    private val nextOffsets = ConcurrentHashMap<String, Int>()

    // Filtered client-side: an empty page would end paging, so read on until one has entries
    private suspend fun getSeriesPage(
        key: String,
        page: Int,
        predicate: (SeriesDto) -> Boolean,
        block: StructuredQueryBuilder.() -> Unit,
    ): MangasPage {
        var nextOffset = if (page == 1) 0 else nextOffsets[key] ?: ((page - 1) * PAGE_SIZE)
        val headers = session().headers()
        while (true) {
            val query = structuredQuery("Series") {
                select(*SERIES_FIELDS, "enabled", "onlyOnMangamo", "onlyTransactional")
                offset(nextOffset)
                limit(PAGE_SIZE)
                block()
            }
            val series = firestore.runQuery(query, headers = headers).map { it.fieldsAs<SeriesDto>() }
            nextOffset += series.size
            nextOffsets[key] = nextOffset
            val mangas = series.filter(predicate).map { it.toSManga() }
            val hasNextPage = series.size == PAGE_SIZE
            if (mangas.isNotEmpty() || !hasNextPage) return MangasPage(mangas, hasNextPage)
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host.removePrefix("www.")) return null
        val seriesId = url.queryParameter(SERIES_QUERY_PARAM)?.toIntOrNull() ?: return null
        return getSeries(seriesId, SERIES_FIELDS.toList()).fieldsAs<SeriesDto>().toSManga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val seriesId = getMangaUrl(manga).toHttpUrl().queryParameter(SERIES_QUERY_PARAM)!!.toInt()
        val mask = buildList {
            if (fetchDetails) addAll(SERIES_FIELDS)
            if (fetchChapters) addAll(SERIES_ACCESS_FIELDS)
        }
        val series = getSeries(seriesId, mask)

        return SMangaUpdate(
            manga = { if (fetchDetails) series.fieldsAs<SeriesDto>().toSManga() else manga },
            chapters = {
                if (fetchChapters) {
                    coroutineScope {
                        val user = async { getUser() }
                        val chapterList = getChapters(seriesId)
                        chapterList.toSChapters(series.fieldsAs(), user.await().isSubscribed == true)
                    }
                } else {
                    chapters
                }
            },
        )
    }

    private suspend fun getSeries(seriesId: Int, mask: List<String>): FirestoreDocument = firestore.getDocument("Series/$seriesId", mask, session().headers())

    private suspend fun getChapters(seriesId: Int): List<ChapterDto> {
        val query = structuredQuery("chapters") {
            select("alwaysFree", "enabled", "id", "seriesId", "chapterNumber", "name", "createdAt", "onlyTransactional", "type")
            orderBy("chapterNumber", descending = true)
        }
        return firestore.runQuery(query, "Series/$seriesId", session().headers()).map { it.fieldsAs<ChapterDto>() }
    }

    private suspend fun getUser(): UserDto {
        val session = session()
        return firestore.getDocument("Users/${session.userId}", listOf("isSubscribed"), session.headers()).fieldsAs<UserDto>()
    }

    private fun List<ChapterDto>.toSChapters(series: SeriesAccessDto, isSubscribed: Boolean): List<SChapter> {
        val hideCoinChapters = HIDE_COIN_MANGA_OPTION_CHAPTERS in coinMangaPref
        return mapNotNull { chapter ->
            if (chapter.enabled != true) return@mapNotNull null
            val chapterNumber = chapter.chapterNumber ?: return@mapNotNull null

            val isFree = chapter.alwaysFree == true || chapterNumber <= (series.maxFreeChapterNumber ?: 0.0)
            val isMetered = chapterNumber <= (series.maxMeteredChapterNumber ?: 0f)
            val isCoin = chapter.onlyTransactional == true || (series.onlyTransactional == true && chapter.isVolume && !isFree)
            if (hideCoinChapters && isCoin) return@mapNotNull null

            chapter.toSChapter(
                chapterNumber,
                when {
                    isCoin -> " \uD83E\uDE99" // coin
                    isFree || isSubscribed -> ""
                    isMetered -> " \uD83D\uDD52" // clock
                    else -> " \uD83D\uDD12" // lock
                },
            )
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = getChapterUrl(chapter).toHttpUrl()
        val seriesId = url.queryParameter(SERIES_QUERY_PARAM)!!.toInt()
        val chapterId = url.queryParameter(CHAPTER_QUERY_PARAM)!!.toInt()
        val body = PageRequestDto(session().idToken).toJsonRequestBody()
        val pages = client.post("$FUNCTIONS_URL/page/$seriesId/$chapterId", Fetch.XHR, body, ensureSuccess = false).use { response ->
            when {
                response.code == 401 -> throw Exception("You don't have access to this chapter. Paying users can enter their user token in the extension settings.")
                !response.isSuccessful -> throw HttpException(response.code)
                else -> response.parseAs<List<PageDto>>()
            }
        }
        return pages.sortedBy { it.pageNumber }.mapIndexed { index, page -> Page(index, imageUrl = page.uri) }
    }

    private val sessionMutex = Mutex()
    private var currentSession: Session? = null

    private suspend fun session(): Session = sessionMutex.withLock {
        val userId = preferences.getString(USER_TOKEN_PREF, "")!!.ifEmpty {
            signUp().also { preferences.edit().putString(USER_TOKEN_PREF, it).apply() }
        }
        val session = currentSession?.takeIf { it.userId == userId }
        when {
            session == null -> logIn(userId)
            session.expiresAt.hasPassedNow() -> refresh(session) ?: logIn(userId)
            else -> session
        }.also { currentSession = it }
    }

    private fun Session.headers(): Headers = headersBuilder().set("Authorization", "Bearer $idToken").build()

    private suspend fun signUp(): String {
        val url = "$IDENTITY_TOOLKIT_URL:signUp".toHttpUrl().newBuilder().addQueryParameter("key", FIREBASE_API_KEY).build()
        return client.post(url, Fetch.XHR, SignUpRequestDto(returnSecureToken = true).toJsonRequestBody())
            .parseAs<SignUpDto>().localId
    }

    private suspend fun logIn(userId: String): Session {
        val loginBody = LoginRequestDto(PurchaserInfoDto(userId)).toJsonRequestBody()
        val customToken = client.post("$FUNCTIONS_URL/v3/login", Fetch.XHR, loginBody).parseAs<LoginDto>().accessToken

        val url = "$IDENTITY_TOOLKIT_URL:signInWithCustomToken".toHttpUrl().newBuilder().addQueryParameter("key", FIREBASE_API_KEY).build()
        val token = client.post(url, Fetch.XHR, CustomTokenRequestDto(customToken, returnSecureToken = true).toJsonRequestBody())
            .parseAs<TokenDto>()
        return Session(userId, token.idToken, token.refreshToken, token.expiresIn)
    }

    // Null when the refresh token is no longer valid
    private suspend fun refresh(session: Session): Session? {
        val url = "https://securetoken.googleapis.com/v1/token".toHttpUrl().newBuilder().addQueryParameter("key", FIREBASE_API_KEY).build()
        val body = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", session.refreshToken)
            .build()
        val token = client.post(url, Fetch.XHR, body, ensureSuccess = false).use { response ->
            when {
                response.code == 400 -> return null
                !response.isSuccessful -> throw HttpException(response.code)
                else -> response.parseAs<RefreshedTokenDto>()
            }
        }
        return Session(session.userId, token.idToken, token.refreshToken, token.expiresIn)
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        EditTextPreference(screen.context).apply {
            key = USER_TOKEN_PREF
            title = "User Token"
            summary = "If you are a paying user, enter your user token to authenticate."
            dialogMessage = """
            Copy your token from the Mangamo app by going to My Manga > Profile icon (top right) > About and tapping on the "User" string at the bottom.

            Then replace the auto-generated token you see below with your personal token.
            """.trimIndent()
            setDefaultValue("")
        }.also(screen::addPreference)

        MultiSelectListPreference(screen.context).apply {
            key = HIDE_COIN_MANGA_PREF
            title = "Hide Coin Manga"
            summary = """
            Hide manga that require coins.

            For technical reasons, manga where a subscription only gives access to some chapters are not considered coin manga, even if coins are required to access all chapters.
            """.trimIndent()
            entries = arrayOf("Hide in Popular/Latest", "Hide in Search", "Hide Coin Chapters")
            entryValues = arrayOf(OPTION_IN_BROWSE, OPTION_IN_SEARCH, HIDE_COIN_MANGA_OPTION_CHAPTERS)
            setDefaultValue(emptySet<String>())
        }.also(screen::addPreference)

        MultiSelectListPreference(screen.context).apply {
            key = EXCLUSIVES_ONLY_PREF
            title = "Only Show Exclusives"
            summary = "Only show Mangamo-exclusive manga."
            entries = arrayOf("In Popular/Latest", "In Search")
            entryValues = arrayOf(OPTION_IN_BROWSE, OPTION_IN_SEARCH)
            setDefaultValue(emptySet<String>())
        }.also(screen::addPreference)
    }

    private class Session(val userId: String, val idToken: String, val refreshToken: String, expiresIn: Long) {
        val expiresAt: TimeMark = TimeSource.Monotonic.markNow() + (expiresIn - 1).seconds
    }

    companion object {
        private const val USER_TOKEN_PREF = "userToken"
        private const val HIDE_COIN_MANGA_PREF = "hideCoinManga"
        private const val EXCLUSIVES_ONLY_PREF = "onlyShowExclusives"

        private const val OPTION_IN_BROWSE = "inBrowse"
        private const val OPTION_IN_SEARCH = "inSearch"
        private const val HIDE_COIN_MANGA_OPTION_CHAPTERS = "chapters"

        private const val FIREBASE_API_KEY = "AIzaSyCU00GBJ4BPSK5owyaXvHZIXwMJ5Rq5F8c"
        private const val FUNCTIONS_URL = "https://us-central1-mangamoapp1.cloudfunctions.net/api"
        private const val IDENTITY_TOOLKIT_URL = "https://identitytoolkit.googleapis.com/v1/accounts"

        private const val PAGE_SIZE = 50

        private val SERIES_FIELDS = arrayOf(
            "id", "name", "name_lowercase", "description", "authors", "genres", "ongoing", "releaseStatusTag", "titleArt",
        )
        private val SERIES_ACCESS_FIELDS = listOf("maxFreeChapterNumber", "maxMeteredReadingChapterNumber", "onlyTransactional")
    }
}

const val SERIES_QUERY_PARAM = "series"
const val CHAPTER_QUERY_PARAM = "chapter"
