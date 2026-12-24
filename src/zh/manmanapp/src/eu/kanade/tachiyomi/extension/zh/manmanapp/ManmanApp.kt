package eu.kanade.tachiyomi.extension.zh.manmanapp

import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.utils.getBooleanOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonString
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers.Companion.headersOf
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.io.encoding.Base64
import kotlin.random.Random
import kotlin.time.Clock

@Source
abstract class ManmanApp : KeiSource() {

    private val preferences by getPreferencesLazy()

    private val deviceId by lazy {
        preferences.getString(DEVICE_ID_PREF, null) ?: "tmp${Random.nextBytes(16).toHexString()}".also {
            preferences.edit().putString(DEVICE_ID_PREF, it).apply()
        }
    }

    private val apiHeaders = headersOf("User-Agent", "okhttp/3.14.9")

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter()))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(SortFilter.NEWEST)))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val paging = arrayOf("page" to page.toString(), "limit" to PAGE_SIZE.toString())
        val mangas = if (query.isNotBlank()) {
            request<SearchDto>("search/index", "keyword" to query, *paging).getOrNull()?.mangas
        } else {
            val parameters = filters.filterIsInstance<ParameterFilter>().map { it.parameter }
            request<CatalogueDto>("filter/cate-list", *parameters.toTypedArray(), *paging).getOrNull()?.mangas
        }.orEmpty()
        return MangasPage(mangas.map { it.toSManga() }, mangas.size == PAGE_SIZE)
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/comic-${manga.url}.html"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.topPrivateDomain() !in listOf(baseUrl.toHttpUrl().topPrivateDomain(), APP_DOMAIN)) return null
        val (page, id) = LINK_REGEX.find(url.encodedPath)?.destructured ?: return null
        val manga = when (page) {
            "/comic-", "/share/works-" -> SManga(url = id, title = "")
            "/comic/detail-", "/share/comic-" -> getChapter(id).manga.toSManga()
            else -> return null
        }
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) getMangaDetails(manga) else manga },
        chapters = { if (fetchChapters) getChapterList(manga) else chapters },
    )

    private suspend fun getMangaDetails(manga: SManga): SManga {
        val details = getDetails(manga.url)
        // The details only have the wide cover
        val thumbnailUrl = manga.thumbnailUrl ?: getChapter(details.firstChapterId).manga.thumbnailUrl
        return details.toSManga(manga.url, thumbnailUrl)
    }

    private suspend fun getDetails(id: String): DetailsDto = request<DetailsDto>("works/index", "worksId" to id).getOrThrow()

    private suspend fun getChapterList(manga: SManga): List<SChapter> = request<List<ChapterDto>>("works/comic-list", "worksId" to manga.url, "limit" to "9999")
        .getOrNull()
        .orEmpty()
        .map { it.toSChapter() }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = getDetails(manga.url).relatedMangas.map { it.toSManga() }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/comic/detail-${chapter.url}.html"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (chapter.memo.getBooleanOrNull("isOpen") == false) return emptyList()
        return getChapter(chapter.url).toPageList()
    }

    private suspend fun getChapter(id: String): ChapterDetailsDto = request<ChapterDetailsDto>("comic/detail", "comic_id" to id).getOrThrow()

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = request<CategoriesDto>("filter/cate-list").getOrThrow().categories.toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull<Filter<*>>(
            Filter.Header("关键词搜索时，筛选无效"),
            SortFilter(),
            data?.parseAs<List<CategoryDto>>()?.let { CategoryFilter(it) },
            PaymentFilter(),
            StatusFilter(),
        ),
    )

    private suspend inline fun <reified T> request(action: String, vararg parameters: Pair<String, String>): ApiResponse<T> {
        val content = mapOf(
            "api" to action,
            "info" to "5.2.53^^^android^^^^^$deviceId",
            "token" to "manmanDefaultToken",
            *parameters,
        )
        return client.post("https://api.tmanga.com/v3", apiHeaders, Fetch.XHR, encode(content.toJsonString())).parseAs()
    }

    private fun encode(content: String): RequestBody {
        val bytes = "${content}3${Clock.System.now().epochSeconds}".encodeToByteArray()
        val encoded = ByteArray(bytes.size) { index ->
            val byte = bytes[index].toInt() and 0xFF
            val shift = index % 5 + 1
            when {
                byte >= 127 -> byte - 125
                index / 5 % 2 == 0 -> byte + 110 + shift
                else -> byte + 110 - shift
            }.toByte()
        }
        return Base64.encode(encoded).toRequestBody()
    }

    companion object {
        private const val DEVICE_ID_PREF = "device_id"
        private const val PAGE_SIZE = 50
        private const val APP_DOMAIN = "tmanga.com"
        private val LINK_REGEX = Regex("""^(/.+-)(\d+)\.html""")
    }
}
