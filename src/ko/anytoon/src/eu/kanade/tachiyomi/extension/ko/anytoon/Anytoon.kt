package eu.kanade.tachiyomi.extension.ko.anytoon

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstance
import keiyoushi.utils.getBoolean
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

@Source
abstract class Anytoon : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = browse(page, ListFilter.POPULAR)

    override suspend fun getLatestMangaList(page: Int): MangasPage = browse(page, ListFilter.LATEST)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) return search(page, query.trim())
        return browse(
            page,
            filters.firstInstance<ListFilter>().selected,
            filters.firstInstance<GenreFilter>().selected,
            filters.firstInstance<CompletedFilter>().state,
        )
    }

    private suspend fun browse(page: Int, list: ListOption, genre: String = "ALL", completedOnly: Boolean = false): MangasPage {
        var index = page - 1
        while (true) {
            val result = api<MangaListDto>("webtoons/${list.path}") {
                list.params.forEach { (key, value) -> addQueryParameter(key, value) }
                addQueryParameter("genre", genre)
                if (completedOnly) addQueryParameter("completedOnly", "true")
                addQueryParameter("ageType", ageType())
                addQueryParameter("page", index.toString())
                addQueryParameter("size", PAGE_SIZE.toString())
            }
            val mangas = result.items.filterNot { it.isAdultTeaser }.map { it.toSManga() }
            // Some pages list adult series only, and an empty one would end the list in the app
            if (mangas.isNotEmpty() || !result.hasNext) return MangasPage(mangas, result.hasNext)
            index++
        }
    }

    // Without a type the results also list novels
    private suspend fun search(page: Int, query: String): MangasPage = coroutineScope {
        val results = listOf("webtoon", "comic").map { type ->
            async {
                api<SearchDto>("search") {
                    addQueryParameter("keyword", query)
                    addQueryParameter("type", type)
                    addQueryParameter("ageType", ageType())
                    addQueryParameter("page", page.toString())
                    addQueryParameter("size", PAGE_SIZE.toString())
                }
            }
        }.awaitAll()
        MangasPage(results.flatMap { it.items }.map { it.toSManga() }, results.any { it.hasNext })
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/webtoon/episode/${manga.url}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.topPrivateDomain() != baseUrl.toHttpUrl().topPrivateDomain() || url.pathSegments.size < 3) return null
        val (section, page, id) = url.pathSegments
        if (section != "webtoon" || page !in listOf("episode", "view")) return null
        return getMangaUpdate(SManga(url = id, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        // The episode a visitor can read is only named by the series
        val series = getSeries(manga.url)
        return SMangaUpdate(series.toSManga()) { if (fetchChapters) getChapterList(series) else chapters }
    }

    private suspend fun getSeries(id: String): SeriesDto = api("webtoons/$id")

    private suspend fun getChapterList(series: SeriesDto): List<SChapter> {
        val isMember = session() != null
        val episodes = mutableListOf<EpisodeDto>()
        do {
            val page = api<List<EpisodeDto>>("webtoons/${series.id}/episodes") {
                addQueryParameter("page", (episodes.size / PAGE_SIZE).toString())
                addQueryParameter("size", PAGE_SIZE.toString())
            }
            episodes += page
        } while (page.size == PAGE_SIZE)
        return episodes.map { it.toSChapter(series, isMember) }
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = api<List<MangaDto>>("webtoons/${manga.url}/similar") {
        addQueryParameter("limit", "30")
        addQueryParameter("ageType", ageType())
    }.filterNot { it.isAdultTeaser }.map { it.toSManga() }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/webtoon/view/${chapter.memo.getString("series")}/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (!chapter.memo.getBoolean("isReadable")) return emptyList()
        val series = chapter.memo.getString("series")
        val path = if (chapter.memo.getBoolean("isSample")) "webtoons/$series/first-episode" else "viewer/webtoon/$series/${chapter.url}"
        return api<ViewerDto>(path).htmlBody.orEmpty()
            .asJsoup(baseUrl)
            .select("img")
            .mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("src")) }
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        Filter.Header("검색어를 입력하면 필터가 적용되지 않습니다"),
        ListFilter(),
        GenreFilter(),
        CompletedFilter(),
    )

    private suspend inline fun <reified T> api(path: String, params: HttpUrl.Builder.() -> Unit = {}): T {
        val url = baseUrl.toHttpUrl().newBuilder().addPathSegments("api/$path").apply(params).build()
        val session = session()
        var response = request<T>(url, session?.token)
        if (session != null && response.code == TOKEN_EXPIRED) response = request(url, renewSession(session)?.token)
        return response.data ?: throw Exception(
            when (response.code) {
                LOGIN_REQUIRED, TOKEN_EXPIRED -> "WebView에서 로그인하세요"
                else -> response.message
            },
        )
    }

    private suspend inline fun <reified T> request(url: HttpUrl, token: String?): ResponseDto<T> = parse {
        client.get(url, headersBuilder().apply { token?.let { set("Authorization", "Bearer $it") } }.build(), Fetch.XHR)
    }

    // The site sends its own errors with a status of 200, except for a refused token
    private inline fun <reified T> parse(call: () -> Response): ResponseDto<T> = try {
        call().parseAs()
    } catch (e: HttpException) {
        if (e.code != 401) throw e
        ResponseDto(TOKEN_EXPIRED, null, null)
    }

    private class Session(val token: String, val isAdult: Boolean)

    private val sessionLock = Mutex()

    private var currentSession: Session? = null

    private fun cookie(name: String) = client.cookieJar.loadForRequest(baseUrl.toHttpUrl()).firstOrNull { it.name == name }?.value

    private suspend fun session(): Session? = if (cookie("anytoon_auth") == null) null else currentSession ?: renewSession(null)

    // The site keeps the token of a member in memory, and gets the next one with the cookies of the login
    private suspend fun renewSession(expired: Session?): Session? = sessionLock.withLock {
        // Renewed meanwhile by another call
        if (currentSession !== expired) return@withLock currentSession
        val token = parse<TokenDto> { client.post("$baseUrl/api/auth/refresh", Fetch.XHR, ByteArray(0).toRequestBody()) }.data?.accessToken
        currentSession = token?.let {
            Session(it, request<AccountDto>("$baseUrl/api/auth/me".toHttpUrl(), it).data?.adult == true)
        }
        currentSession
    }

    // The site lists adult series to verified members, unless they turned them off
    private suspend fun ageType() = if (session()?.isAdult == true && cookie("anytoon_adult_mode") != "0") "A" else "N"

    companion object {
        private const val PAGE_SIZE = 100
        private const val TOKEN_EXPIRED = 4001
        private const val LOGIN_REQUIRED = 8000
    }
}
