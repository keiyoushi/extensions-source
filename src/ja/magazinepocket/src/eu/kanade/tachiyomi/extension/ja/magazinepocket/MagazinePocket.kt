package eu.kanade.tachiyomi.extension.ja.magazinepocket

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.firstInstance
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import keiyoushi.utils.sha512
import keiyoushi.utils.string
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException

@Source
abstract class MagazinePocket :
    KeiSource(),
    ConfigurableSource {
    private val domain get() = baseUrl.toHttpUrl().host
    private val apiUrl get() = "https://api.$domain"
    private val pageLimit = 25
    private val preferences by getPreferencesLazy()

    override fun Headers.Builder.configureHeaders() = set("X-Manga-Platform", "3")
        .set("X-Manga-Is-Crawler", "false")

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(ImageInterceptor())
        addInterceptor { chain ->
            val request = chain.request()
            val response = chain.proceed(request)
            if (response.code == 400 && request.url.pathSegments.last().contains("viewer")) {
                throw IOException("Log in via WebView and rent or purchase this chapter to read.")
            }
            response
        }
    }

    override suspend fun getPopularManga(page: Int): MangasPage = getRanking("30", page)

    private suspend fun getRanking(rankingId: String, page: Int): MangasPage {
        val offset = (page - 1) * pageLimit
        val url = "$apiUrl/ranking/all".toHttpUrl().newBuilder()
            .addQueryParameter("ranking_id", rankingId)
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("limit", "26")
            .build()

        val titleIds = hashedGet(url).parseAs<RankingApiResponse>().rankingTitleList
            .map { it.id.toString().padStart(5, '0') }

        if (titleIds.isEmpty()) return MangasPage(emptyList(), false)

        val hasNextPage = titleIds.size > pageLimit
        val detailsUrl = "$apiUrl/title/list".toHttpUrl().newBuilder()
            .addQueryParameter("title_id_list", titleIds.take(pageLimit).joinToString(","))
            .build()

        val result = hashedGet(detailsUrl).parseAs<TitleListResponse>()
        val mangas = result.titleList.map { it.toSManga() }
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getLatestUpdates(page: Int): MangasPage {
        val result = hashedGet("$apiUrl/web/title/weekly".toHttpUrl()).parseAs<TitleListResponse>()
        val mangas = result.titleList
            .sortedByDescending { it.episodeFreeUpdated }
            .map { it.toSManga() }

        return MangasPage(mangas, false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val url = "$apiUrl/web/search/title".toHttpUrl().newBuilder()
                .addQueryParameter("keyword", query)
                .addQueryParameter("limit", "99999")
                .build()

            return hashedGet(url).toMangasPage()
        }

        val categoryFilter = filters.firstInstance<CategoryFilter>()
        if (categoryFilter.type == "ranking") {
            return getRanking(categoryFilter.value, page)
        }

        val url = "$apiUrl/search/title".toHttpUrl().newBuilder()
            .addQueryParameter("genre_id", categoryFilter.value)
            .addQueryParameter("limit", "99999")
            .build()

        return hashedGet(url).toMangasPage()
    }

    private fun Response.toMangasPage(): MangasPage {
        val result = this.parseAs<TitleListResponse>()
        val mangas = result.titleList.map { it.toSManga() }.reversed()
        return MangasPage(mangas, false)
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        CategoryFilter(),
    )

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/title/${manga.url.substringAfterLast("/")}"

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = coroutineScope {
        val titleId = manga.url.substringAfterLast("/") // for old url compatibility
        val title = async {
            val url = "$apiUrl/title/list".toHttpUrl().newBuilder()
                .addQueryParameter("title_id_list", titleId)
                .build()
            hashedGet(url).parseAs<DetailResponse>().titleList.first()
        }

        val details = async {
            if (!fetchDetails) return@async manga
            val result = title.await()
            if (result.genreIdList.isNullOrEmpty()) return@async result.toSManga(null)
            val url = "$apiUrl/genre/list".toHttpUrl().newBuilder()
                .addQueryParameter("genre_id_list", result.genreIdList.joinToString(","))
                .build()

            val genres = hashedGet(url).parseAs<GenreListResponse>().genreList.joinToString { it.genreName }
            result.toSManga(genres)
        }

        val hideLocked = preferences.getBoolean(HIDE_LOCKED_PREF_KEY, false)
        val chapterList = async {
            if (!fetchChapters) return@async chapters
            val episodeIds = title.await().episodeIdList
            if (episodeIds.isNullOrEmpty()) return@async emptyList()

            val clientId = getClientId()
            val episodes = mutableListOf<Episode>()
            for (ids in episodeIds.chunked(50)) {
                val episodeIdList = ids.joinToString(",")
                val body = FormBody.Builder()
                    .add("episode_id_list", episodeIdList)
                    .build()

                episodes += client.post("$apiUrl/episode/list", hashedHeaders(mapOf("episode_id_list" to episodeIdList), clientId), Fetch.XHR, body)
                    .parseAs<EpisodeListResponse>().episodeList
            }

            episodes
                .filter { !hideLocked || !it.isLocked }
                .map { it.toSChapter() }
                .reversed()
        }

        SMangaUpdate(
            details.await(),
            chapterList.await(),
        )
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/title/${chapter.memo["titleId"]!!.string}/episode/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = "$apiUrl/web/episode/viewer".toHttpUrl().newBuilder()
            .addQueryParameter("episode_id", chapter.url)
            .build()

        val result = hashedGet(url, getClientId()).parseAs<ViewerApiResponse>()
        return result.pageList.mapIndexed { index, imageUrl ->
            Page(index, imageUrl = "$imageUrl#${result.scrambleSeed}:${result.titleId}:${result.episodeId}")
        }
    }

    private fun generateHash(params: Map<String, String>, birthday: String = "", expires: String = ""): String {
        val paramStrings = params.toSortedMap().map { (key, value) ->
            getHashedParam(key, value)
        }

        val joinedParams = paramStrings.joinToString(",")
        val hash1 = joinedParams.sha256().toHexString()
        val cookieHash = getHashedParam(birthday, expires)
        val finalString = "$hash1$cookieHash"
        return finalString.sha512().toHexString()
    }

    private fun getHashedParam(key: String, value: String): String {
        val keyHash = key.sha256().toHexString()
        val valueHash = value.sha512().toHexString()
        return "${keyHash}_$valueHash"
    }

    private fun hashedHeaders(params: Map<String, String>, clientId: String? = null): Headers = headersBuilder()
        .set("X-Manga-Hash", generateHash(params))
        .apply { if (clientId != null) set("X-Manga-Client-Id", clientId) }
        .build()

    private suspend fun hashedGet(url: HttpUrl, clientId: String? = null): Response {
        val queryParams = url.queryParameterNames.associateWith { url.queryParameter(it)!! }
        return client.get(url, hashedHeaders(queryParams, clientId), Fetch.XHR)
    }

    // Logged in: the account's user_id. Logged out: "0".
    private suspend fun getClientId(): String {
        val userId = try {
            hashedGet("$apiUrl/account".toHttpUrl()).parseAs<JsonElement>().findUserId()
        } catch (e: Exception) {
            null
        }
        return userId ?: "0"
    }

    private fun JsonElement.findUserId(): String? = when (this) {
        is JsonObject -> {
            (this["user_id"] as? JsonPrimitive)?.contentOrNull
                ?: values.firstNotNullOfOrNull { it.findUserId() }
        }
        is JsonArray -> firstNotNullOfOrNull { it.findUserId() }
        else -> null
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = HIDE_LOCKED_PREF_KEY
            title = "Hide Locked Chapters"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        private const val HIDE_LOCKED_PREF_KEY = "hide_locked"
    }
}
