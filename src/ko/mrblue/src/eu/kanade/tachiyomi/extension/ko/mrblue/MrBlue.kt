package eu.kanade.tachiyomi.extension.ko.mrblue

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getBoolean
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.Locale
import java.util.UUID

@Source
abstract class MrBlue :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    private val showAdult get() = preferences.getBoolean(PREF_SHOW_ADULT, false)

    private val apiHeaders get() = headersBuilder()
        .set("Mrblue-Channel", CHANNEL)
        .set("Mrblue-Auth-Token", randomToken())
        .build()

    // The pages draw a new one for each call, the session is in the cookies
    private fun randomToken() = UUID.randomUUID().toString().replace("-", "")

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(SortFilter.LATEST)))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = coroutineScope {
        val type = filters.firstInstanceOrNull<TypeFilter>()?.selected
        val lists = listOf(TypeFilter.WEBTOON, TypeFilter.COMIC)
            .filter { type == null || it == type }
            .map { async { getMangaList(it, page, query.trim(), filters) } }
            .awaitAll()
        MangasPage(
            // The first webtoon, the first comic, the second webtoon...
            lists.flatMap { it.contents.withIndex() }
                .sortedBy { it.index }
                .map { it.value }
                .filterNot { it.isSpecialSet }
                .map { it.toSManga() },
            lists.any { page * PAGE_SIZE < it.totalCount },
        )
    }

    private suspend fun getMangaList(type: String, page: Int, query: String, filters: FilterList): MangaListDto {
        val sort = filters.firstInstanceOrNull<SortFilter>()?.selected
        val status = filters.firstInstanceOrNull<StatusFilter>()?.selected
        val url = "$baseUrl/home/api/v1/${if (query.isEmpty()) "contents" else "search/contents"}".toHttpUrl().newBuilder()
            .addQueryParameter("contentType", type)
            .addQueryParameter("page", page.toString())
            .addQueryParameter("size", PAGE_SIZE.toString())
        if (query.isEmpty()) {
            mapOf(
                "sort" to (sort ?: "RANK"),
                "completionStatus" to status,
                "genreIds" to filters.firstInstanceOrNull<GenreFilter>()?.selected,
                "newReleaseWithDays" to filters.firstInstanceOrNull<ReleaseFilter>()?.selected,
                "eventTypes" to filters.firstInstanceOrNull<EventFilter>()?.selected,
                "ageRatingType" to if (showAdult) null else "EXCLUDE_ADULT",
            ).forEach { (name, value) -> if (!value.isNullOrEmpty()) url.addQueryParameter(name, value) }
        } else {
            url.addQueryParameter("query", query)
                .addQueryParameter("sort", sort ?: "RELEVANCE")
                .addQueryParameter("filters", listOfNotNull(status?.lowercase(Locale.ROOT), if (showAdult) null else "adultExcluded").joinToString(","))
        }
        return client.get(url.build(), apiHeaders, Fetch.XHR).parseAs()
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/${if (manga.url.startsWith("wt_")) "webtoon" else "comic"}/detail/${manga.url}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        // The desktop pages have no "detail", and the reader has the number of the volume next
        val segments = url.pathSegments.filterNot { it == "detail" }
        if (url.topPrivateDomain() != baseUrl.toHttpUrl().topPrivateDomain() || segments.size < 2 || segments[0] !in listOf("webtoon", "comic", "comics")) return null
        return getMangaUpdate(SManga(url = segments[1], title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) getProduct(manga.url).toSManga() else manga },
        chapters = { if (fetchChapters) getChapterList(manga.url) else chapters },
    )

    private suspend fun getProduct(id: String): ProductResponseDto = callProductApi("product/detail", id) {
        put("adultLevel", 0)
    }

    private suspend fun getChapterList(id: String): List<SChapter> {
        val isLoggedIn = client.cookieJar.loadForRequest(baseUrl.toHttpUrl()).any { it.name == "MRBLUE_SESSION" }
        return callProductApi<VolumeListDto>("product/detail/volume", id) {
            put("startVol", 0)
            put("direct", "ALL")
        }.volumes.map { it.toSChapter(id, isLoggedIn) }.asReversed()
    }

    private suspend inline fun <reified T> callProductApi(path: String, id: String, fields: JsonObjectBuilder.() -> Unit): T {
        val body = buildJsonObject {
            put("uid", "")
            put("channel", CHANNEL)
            put("pid", id)
            fields()
        }
        return client.post("$baseUrl/home/api/gateway/protocol/appapi/mb/$path", apiHeaders, Fetch.XHR, body.toJsonRequestBody()).parseAs()
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val product = getProduct(manga.url).getProduct()
        return callProductApi<RelatedDto>("v2/product/detail/related-prod", manga.url) {
            put("section", product.section)
            put("genreCode", product.genreCode)
            putJsonArray("authors") {
                product.authors.forEach { addJsonObject { put("authorId", it.id) } }
            }
        }.products
            .filterNot { it.isNovel || (it.isAdult && !showAdult) }
            .map { it.toSManga() }
            .distinctBy { it.url }
    }

    override fun getChapterUrl(chapter: SChapter): String = "$READER_URL/comics/${chapter.memo.getString("manga")}/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val headers = apiHeaders.newBuilder()
            .set("X-Auth-Token", randomToken())
            .set("X-Client-Agent", "daddy-mobile/2.45.0")
            .set("X-Wasm-Support", "N")
            .build()
        val referer = Fetch.XHR.from(getChapterUrl(chapter))
        fun accessUrl(mode: String) = "$READER_URL/home/api/gateway/api/v4/contents/access/${chapter.memo.getString("manga")}/${chapter.url}?mode=$mode&channel=$CHANNEL"
        val response = try {
            client.get(accessUrl("view"), headers, referer)
        } catch (e: HttpException) {
            if (e.code != 401) throw e
            try {
                client.get(accessUrl("preview"), headers, referer)
            } catch (e2: HttpException) {
                if (e2.code != 401) throw e2
                if (chapter.memo.getBoolean("isPaid")) return emptyList()
                throw Exception("WebView에서 로그인하세요")
            }
        }
        return response.parseAs<PagesDto>().images.mapIndexed { index, image -> Page(index, imageUrl = image) }
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        TypeFilter(),
        SortFilter(),
        StatusFilter(),
        Filter.Separator(),
        Filter.Header("검색어가 있으면 아래 필터는 적용되지 않습니다"),
        GenreFilter(showAdult),
        ReleaseFilter(),
        EventFilter(),
    )

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHOW_ADULT
            title = "성인 작품 표시"
            summary = "목록과 검색에 성인 작품을 함께 표시합니다. 표지를 보고 읽으려면 성인 인증을 한 계정으로 WebView에서 로그인하세요."
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        private const val READER_URL = "https://viewer.mrblue.com"
        private const val CHANNEL = "AW"
        private const val PAGE_SIZE = 30
        private const val PREF_SHOW_ADULT = "show_adult"
    }
}
