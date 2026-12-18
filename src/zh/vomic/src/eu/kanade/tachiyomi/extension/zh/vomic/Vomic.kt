package eu.kanade.tachiyomi.extension.zh.vomic

import android.text.InputType
import androidx.preference.EditTextPreference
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
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response

@Source
abstract class Vomic :
    KeiSource(),
    ConfigurableSource {
    private val baseHost get() = baseUrl.toHttpUrl().host

    private val apiHost get() = "api.$baseHost"

    private fun apiUrl(path: String) = HttpUrl.Builder()
        .scheme("https")
        .host(apiHost)
        .addPathSegments("pics_new/pics")
        .addPathSegments(path)

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(SignInterceptor(apiHost))
    }

    override fun Headers.Builder.configureHeaders() = apply {
        set("user-agent", "Dart/3.13 (dart:io)")
        set("platform", "android")
        set("hide-content", "0")
        set("name", "pics")
        set("version", "1.2.1")
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(1)))

    override suspend fun getLatestMangaList(page: Int) = client.get(
        apiUrl("c/getUpdateBook").apply {
            addQueryParameter("page", "$page")
            addQueryParameter("limit", "$UPDATE_LIMIT")
        }.build(),
        Fetch.XHR,
    ).parse<List<Manga>>().let {
        MangasPage(it.map { it.toSManga() }, it.size >= UPDATE_LIMIT)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val limit = if (query.isEmpty()) MANGA_LIMIT else SEARCH_LIMIT
        val url = apiUrl("c/getCartoonList").apply {
            addQueryParameter("page", "$page")
            addQueryParameter("limit", "$limit")

            if (query.isNotEmpty()) {
                addQueryParameter("keyword", query)
            } else {
                filters.forEach { filter ->
                    when (filter) {
                        is CategoryFilter -> addQueryParameter("cat_id", filter.toUriPart())
                        is SortFilter -> addQueryParameter("sort", filter.toUriPart())
                        is StatusFilter -> addQueryParameter("process", filter.toUriPart())
                        is CreativityFilter -> addQueryParameter("creativity", filter.toUriPart())
                        is RegionFilter -> addQueryParameter("region", filter.toUriPart())
                        is DisplayTypeFilter -> addQueryParameter("dis_type", filter.toUriPart())
                        else -> {}
                    }
                }
            }
        }.build()

        val mangas = client.get(url, Fetch.XHR).parse<List<Manga>>().map { it.toSManga() }
        return MangasPage(mangas, mangas.size >= limit)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != baseHost || url.pathSegments.firstOrNull() !in setOf("detail", "chapter")) return null
        val mangaId = url.pathSegments.getOrNull(1)?.toIntOrNull()?.toString() ?: return null
        return fetchManga(mangaId).toSManga()
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/detail/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val details = fetchManga(manga.url)

        return SMangaUpdate(
            details.toSManga(),
            details.chapters.map { it.toSChapter() },
        )
    }

    private suspend fun fetchManga(mangaId: String) = client.get(
        apiUrl("c/getCartoonInfoV1")
            .addQueryParameter("car_id", mangaId)
            .build(),
        Fetch.XHR,
    ).parse<Manga>()

    override fun getChapterUrl(chapter: SChapter): String {
        val (mangaId, chapterId) = chapter.url.split("/")
        return "$baseUrl/chapter/$mangaId/$chapterId"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (_, chapterId) = chapter.url.split("/")
        val usedToken = token
        var response = fetchChapterInfo(chapterId)

        if (response.code == 401) {
            response.close()
            login(usedToken)
            response = fetchChapterInfo(chapterId)
        }

        if (!response.isSuccessful) {
            response.close()
            throw HttpException(response.code)
        }

        return response.parse<Pages>().images.mapIndexedNotNull { index, image ->
            image.url?.let { Page(index, imageUrl = it) }
        }
    }

    private suspend fun fetchChapterInfo(chapterId: String) = client.get(
        apiUrl("c/getChapterInfo")
            .addQueryParameter("c_id", chapterId)
            .build(),
        authHeaders,
        Fetch.XHR,
        ensureSuccess = false,
    )

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = client.get(apiUrl("c/getDetailRecommendList").build(), Fetch.XHR)
        .parse<List<Manga>>().map { it.toSManga() }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData() = client.get(
        apiUrl("c/getCatList").build(),
        Fetch.XHR,
    ).parse<List<Category>>().associate { it.name to it.id }.toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        buildList {
            add(SortFilter())
            add(StatusFilter())
            add(CreativityFilter())
            add(RegionFilter())
            add(DisplayTypeFilter())

            data?.parseAs<Map<String, Int>>().orEmpty()
                .takeIf { it.isNotEmpty() }
                ?.let { add(CategoryFilter(it)) }
        },
    )

    private val preferences = getPreferences()

    private var token: String
        get() = preferences.getString(PREF_TOKEN, "")!!
        set(value) = preferences.edit().putString(PREF_TOKEN, value).apply()

    private val loginMutex = Mutex()

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        EditTextPreference(screen.context).apply {
            key = PREF_EMAIL
            title = "📧 邮箱"
            setDefaultValue("")
            setOnPreferenceChangeListener { _, _ ->
                token = ""
                true
            }
        }.let(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = PREF_PASSWORD
            title = "🔑 密码"
            setDefaultValue("")
            setOnBindEditTextListener {
                it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            setOnPreferenceChangeListener { _, _ ->
                token = ""
                true
            }
        }.let(screen::addPreference)
    }

    private val authHeaders get() = headersBuilder()
        .set("Authorization", "Bearer $token")
        .build()

    private suspend fun login(staleToken: String) = loginMutex.withLock {
        if (token != staleToken) return@withLock

        val email = preferences.getString(PREF_EMAIL, "")!!
        val password = preferences.getString(PREF_PASSWORD, "")!!

        if (email.isEmpty() || password.isEmpty()) {
            throw Exception("请在设置中填写邮箱和密码以访问内容")
        }

        token = client.post(
            apiUrl("login").build(),
            Fetch.XHR,
            LoginPayload(email, password).toJsonRequestBody(),
        ).parseAs<LoginResult>().result
    }

    private inline fun <reified T> Response.parse(): T = parseAs<Result<T>>().result

    private companion object {
        const val MANGA_LIMIT = 20
        const val SEARCH_LIMIT = 10
        const val UPDATE_LIMIT = 15
        const val PREF_EMAIL = "email"
        const val PREF_PASSWORD = "password"
        const val PREF_TOKEN = "token"
    }
}
