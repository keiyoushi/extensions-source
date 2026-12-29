package eu.kanade.tachiyomi.extension.ko.mcomics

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
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class Mcomics :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    private val sessionToken get() = client.cookieJar.loadForRequest(baseUrl.toHttpUrl())
        .firstOrNull { it.name == "mcomics-access-token" }?.value

    private val apiHeaders get() = headersBuilder()
        .set("X-Response-Version", "2")
        .apply { sessionToken?.let { set("Authorization", "Bearer $it") } }
        .build()

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(SortFilter.LATEST)))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sort = (filters.firstInstanceOrNull<SortFilter>() ?: SortFilter()).selected
        val showAdult = isAdultMode()
        val body = buildJsonObject {
            put("type", (filters.firstInstanceOrNull<TypeFilter>() ?: TypeFilter()).selected)
            put("adult", if (showAdult) "y" else "n")
            put("isEnd", if (filters.firstInstanceOrNull<CompletedFilter>()?.state == true) "y" else "n")
            put("pageNum", page)
            put("pageSize", PAGE_SIZE)
            if (query.isBlank()) {
                put("sort", sort)
                putJsonArray("tagIds") {
                    filters.filterIsInstance<TagFilter>().flatMap { it.selected }.forEach { add(it) }
                }
            } else {
                put("orders", sort)
                put("title", query.trim())
            }
        }
        val mangas = if (query.isBlank()) {
            callApi<MangaListDto>("search/by-tags", body).mangas
        } else {
            callApi<SearchDto>("search", body).lists.flatMap { it.mangas }
        }
        return MangasPage(mangas.toSMangaList(showAdult), mangas.size >= PAGE_SIZE)
    }

    private fun List<MangaDto>.toSMangaList(showAdult: Boolean) = filterNot { it.isNovel || (it.isAdult && !showAdult) }.map { it.toSManga() }

    // The site shows adult works only to accounts that have verified their age
    private suspend fun isAdultMode() = preferences.getBoolean(PREF_SHOW_ADULT, false) && isVerifiedAdult()

    private suspend fun isVerifiedAdult(): Boolean = try {
        sessionToken != null && callApi<AccountDto>("auth/context").isAdult
    } catch (e: HttpException) {
        if (e.code != 401) throw e
        false
    }

    private suspend fun requireVerifiedAdult() {
        if (!isVerifiedAdult()) throw Exception("WebView에서 로그인하고 성인 인증을 하세요")
    }

    private suspend inline fun <reified T> callApi(path: String, body: JsonObject? = null): T {
        val url = "$API_URL/$path"
        val response = if (body == null) {
            client.get(url, apiHeaders, Fetch.XHR)
        } else {
            client.post(url, apiHeaders, Fetch.XHR, body.toJsonRequestBody())
        }
        return response.parseAs<ResponseDto<T>>().data
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/${manga.path}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val (type, id) = url.pathSegments.takeIf { it.size >= 2 } ?: return null
        if (url.topPrivateDomain() != baseUrl.toHttpUrl().topPrivateDomain() || type !in listOf(WEBTOON, COMIC) || id.toLongOrNull() == null) return null
        val manga = SManga(url = id, title = "", memo = buildJsonObject { put("type", type) })
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val details = getDetails(manga)
        return SMangaUpdate(
            manga = { if (fetchDetails) details.toSManga(manga) else manga },
            chapters = { if (fetchChapters) details.toSChapterList(manga, isLoggedIn = sessionToken != null) else chapters },
        )
    }

    private suspend fun getDetails(manga: SManga): MangaDetailsDto {
        val details = callApi<MangaDetailsDto>("cartoon/detail/${if (manga.isWebtoon) 1 else 5}/${manga.url}")
        if (details.isAdult) requireVerifiedAdult()
        return details
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = getDetails(manga).recommendations
        .toSMangaList(isAdultMode())
        .distinctBy { it.url }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/${chapter.memo.getString("manga")}/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (chapter.memo.getBoolean("isPaid")) return emptyList()
        if (chapter.memo.getBoolean("isAdult")) requireVerifiedAdult()
        return callApi<PagesDto>("cartoon/file/${chapter.url}").images
            .ifEmpty { throw Exception("WebView에서 로그인하세요") }
            .mapIndexed { index, image -> Page(index, imageUrl = image) }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = callApi<TagGroupsDto>("search/tag-groups?type=A&adult=n&isEnd=n").groups.toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOf(
            TypeFilter(),
            SortFilter(),
            CompletedFilter(),
            Filter.Separator(),
            Filter.Header("검색어가 있으면 아래 필터는 적용되지 않습니다"),
        ) + data?.parseAs<List<TagGroupDto>>().orEmpty().map(::TagFilter),
    )

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHOW_ADULT
            title = "성인 작품 표시"
            summary = "목록과 검색에 성인 작품을 함께 표시합니다. 성인 인증을 한 계정으로 WebView에서 로그인해야 합니다."
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        private const val API_URL = "https://api.mcomics.co.kr/api/user"
        private const val PAGE_SIZE = 40
        private const val PREF_SHOW_ADULT = "show_adult"
    }
}
