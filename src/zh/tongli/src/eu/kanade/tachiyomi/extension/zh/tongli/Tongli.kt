package eu.kanade.tachiyomi.extension.zh.tongli

import android.text.InputType
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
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
import keiyoushi.utils.getPreferences
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@Source
abstract class Tongli :
    KeiSource(),
    ConfigurableSource {
    private val apiUrl = "https://api.tongli.tw"

    private val preferences = getPreferences()

    override fun OkHttpClient.Builder.configureClient() = addInterceptor { chain ->
        val request = chain.request()
        val response = chain.proceed(request)
        if (response.code != 403 || request.url.host != IMAGE_HOST) return@addInterceptor response
        response.close()
        val (_, chapterId) = request.url.pathSegments
        val imageUrl = refreshedImages(chapterId).first { it.encodedPath == request.url.encodedPath }
        chain.proceed(request.newBuilder().url(imageUrl).build())
    }

    // Popular

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val response = client.get("$apiUrl/SellRanking/1", Fetch.XHR)
        val mangas = response.parseAs<PopularResponseDto>().rankingSet[0].week.map {
            it.toSManga()
        }
        return MangasPage(mangas, false)
    }

    // Latest

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val responseDto = client.get(
            "$apiUrl/SellShelf/6e7e5b75-1acd-4b7c-0097-08d6179fc10a/$page?pageSize=20",
            Fetch.XHR,
        ).parseAs<LatestResponseDto>()
        val mangas = responseDto.books.map {
            it.toSManga()
        }
        return MangasPage(mangas, responseDto.totalPage > responseDto.page)
    }

    // Search

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val id = url.queryParameter("id") ?: return null
        val isSerial = url.queryParameter("isSerials") ?: return null
        return getMangaDetails(id, isSerial)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("SearchStr", query)
            .build()

        val response = client.post("$apiUrl/Search", Fetch.XHR, requestBody)
        val mangas = response.parseAs<List<MangaDto>>().map {
            it.toSManga()
        }
        return MangasPage(mangas, false)
    }

    // Related
    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = client.get(
        "$apiUrl/Book/MutualsLike/${manga.url.substringBefore(",")}",
        Fetch.XHR,
    ).parseAs<List<MangaDto>>().map { it.toSManga() }

    // mangaUpdate

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val id = manga.url.substringBefore(",")
        val isSerial = manga.url.substringAfter(",")

        return SMangaUpdate(
            manga = { if (fetchDetails) getMangaDetails(id, isSerial) else manga },
            chapters = {
                if (fetchChapters) {
                    client.get(
                        "$apiUrl/Book/BookVol/$id?bookID=null&isSerial=$isSerial",
                        headersBuilder().addToken(getToken()),
                        Fetch.XHR,
                    ).parseAs<List<ChapterDto>>()
                        .filterNot { it.isUpcoming }
                        .map { it.toSChapter() }
                        .reversed()
                } else {
                    chapters
                }
            },
        )
    }

    private suspend fun getMangaDetails(id: String, isSerial: String) = client.get(
        "$apiUrl/Book?bookGroupID=$id&isSerial=$isSerial",
        Fetch.XHR,
    ).parseAs<DetailsDto>().toSManga()

    override fun getMangaUrl(manga: SManga): String {
        val bookGroupID = manga.url.substringBefore(",")
        val isSerial = manga.url.substringAfter(",")
        return "$baseUrl/book?id=$bookGroupID&isGroup=true&isSerials=$isSerial"
    }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/book?id=${chapter.url}&isGroup=false"

    // Pages

    override suspend fun getPageList(chapter: SChapter) = fetchImages(chapter.url).mapIndexed { index, it ->
        Page(index, imageUrl = it.imageURL)
    }

    private suspend fun fetchImages(chapterId: String): List<ImageDto> {
        val response = client.get(
            "$apiUrl/Comic/sas/$chapterId",
            headersBuilder().addToken(getToken()),
            Fetch.XHR,
            ensureSuccess = false,
        )
        return when (response.code) {
            200 -> response.parseAs<PageListResponseDto>().pages
            // The series is closed to the reader's region
            400 -> error(response.parseAs<ErrorDto>().error)
            // The account has not bought the chapter
            404 -> response.use { error("请在插件设置中登录已购买本章节的账号") }
            else -> response.use { throw HttpException(it.code) }
        }
    }

    // Last refreshed chapter, so its other expired pages need no further request
    private var refreshed: RefreshedImages? = null

    // Page links last five to ten minutes, while the app keeps them in its page list cache
    @Synchronized
    private fun refreshedImages(chapterId: String): List<HttpUrl> {
        refreshed?.takeIf { it.chapterId == chapterId && Clock.System.now() - it.fetched < 4.minutes }?.let { return it.images }
        val images = try {
            runBlocking { fetchImages(chapterId) }.map { it.imageURL.toHttpUrl() }
        } catch (e: Exception) {
            throw e as? IOException ?: IOException(e.message, e)
        }
        refreshed = RefreshedImages(chapterId, Clock.System.now(), images)
        return images
    }

    private class RefreshedImages(val chapterId: String, val fetched: Instant, val images: List<HttpUrl>)

    private suspend fun getToken(): String {
        val token = preferences.getString(PREF_TOKEN, "")!!
        val expires = preferences.getLong(PREF_EXPIRES, 0)
        if (token.isEmpty()) {
            val email = preferences.getString(PREF_EMAIL, "")!!
            val password = preferences.getString(PREF_PASSWORD, "")!!
            if (email.isEmpty()) {
                return loginAnonymous()
            }
            return login(email, password)
        }
        if (expires < Clock.System.now().toEpochMilliseconds()) {
            val refreshToken = preferences.getString(PREF_REFRESH_TOKEN, "")!!
            return refresh(refreshToken)
        }
        return token
    }

    private suspend fun login(email: String, password: String): String {
        val requestBody = buildJsonObject {
            put("email", email)
            put("password", password)
            put("returnSecureToken", true)
        }.toJsonRequestBody()
        val response = client.post(VERIFY_PASSWORD_URL, Fetch.XHR, requestBody, ensureSuccess = false)
        if (response.code == 400) {
            response.close()
            // Remove email/password after failed login
            preferences.edit()
                .putString(PREF_EMAIL, "")
                .putString(PREF_PASSWORD, "")
                .apply()
            throw Exception("登录失败")
        }
        return saveToPreferences(response)
    }

    private suspend fun loginAnonymous(): String {
        val requestBody = buildJsonObject {
            put("returnSecureToken", true)
        }.toJsonRequestBody()
        val response = client.post(SIGNUP_URL, Fetch.XHR, requestBody)
        return saveToPreferences(response)
    }

    private suspend fun refresh(refreshToken: String): String {
        val requestBody = buildJsonObject {
            put("grant_type", "refresh_token")
            put("refresh_token", refreshToken)
        }.toJsonRequestBody()
        val response = client.post(REFRESH_TOKEN_URL, Fetch.XHR, requestBody)
        return saveToPreferences(response)
    }

    private fun Headers.Builder.addToken(token: String) = add("Authorization: Bearer $token").build()

    private fun saveToPreferences(response: Response): String {
        val dto = response.parseAs<TokenResponseDto>()
        preferences.edit()
            .putString(PREF_TOKEN, dto.idToken)
            .putString(PREF_REFRESH_TOKEN, dto.refreshToken)
            // Token expires after one hour
            .putLong(PREF_EXPIRES, Clock.System.now().toEpochMilliseconds() + TOKEN_EXPIRES_MS)
            .apply()

        return dto.idToken
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        ListPreference(screen.context).apply {
            EditTextPreference(screen.context).apply {
                key = PREF_EMAIL
                title = "电子邮件"
                summary = "该配置被修改后，会清空令牌(Token)以便重新登录；如果登录失败，会清空该配置"
                setOnPreferenceChangeListener { _, _ ->
                    // clean token after email/password changed
                    preferences.edit().putString(PREF_TOKEN, "").apply()
                    true
                }
            }.let(screen::addPreference)

            EditTextPreference(screen.context).apply {
                key = PREF_PASSWORD
                title = "密码"
                summary = "该配置被修改后，会清空令牌(Token)以便重新登录；如果登录失败，会清空该配置"
                setOnBindEditTextListener {
                    it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                setOnPreferenceChangeListener { _, _ ->
                    // clean token after email/password changed
                    preferences.edit().putString(PREF_TOKEN, "").apply()
                    true
                }
            }.let(screen::addPreference)
        }
    }

    companion object {
        private const val IMAGE_HOST = "tongli-ebook-cdn.azureedge.net"

        private const val PREF_TOKEN = "TOKEN"
        private const val PREF_REFRESH_TOKEN = "REFRESHTOKEN"
        private const val PREF_EXPIRES = "EXPIRES"
        private const val PREF_EMAIL = "EMAIL"
        private const val PREF_PASSWORD = "PASSWORD"

        private const val API_KEY = "AIzaSyAJbYmo7KyhM_7CDXjjFXnp8bdRTNgbUIE"

        private const val IDENTITY_TOOLKIT_URL =
            "https://www.googleapis.com/identitytoolkit/v3/relyingparty"
        private const val VERIFY_PASSWORD_URL =
            "$IDENTITY_TOOLKIT_URL/verifyPassword?key=$API_KEY"
        private const val SIGNUP_URL =
            "$IDENTITY_TOOLKIT_URL/signupNewUser?key=$API_KEY"
        private const val REFRESH_TOKEN_URL =
            "https://securetoken.googleapis.com/v1/token?key=$API_KEY"

        private const val TOKEN_EXPIRES_MS = 3_600_000L
    }
}
