package eu.kanade.tachiyomi.extension.zh.mojoin

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.aesCbc
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.decodeHex
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha512
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.buffer
import okio.cipherSource
import kotlin.io.encoding.Base64
import kotlin.uuid.Uuid

@Source
abstract class Mojoin : KeiSource() {

    private val visitorId by lazy { Uuid.random().toString() }

    override fun Headers.Builder.configureHeaders() = set("device", "web").set("uuid", visitorId)

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::decodeImage)

    private fun decodeImage(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        val imageKey = chain.request().url.fragment
        if (imageKey == null || !response.isSuccessful) return response

        val (key, iv) = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(imageKey)
            .aesDecrypt(aesCbc(KEY.copyOf(32), KEY.copyOfRange(15, 31)))
            .decodeToString()
            .split(":")
        val dataUri = response.body.source().cipherSource(aesCbc(key.decodeHex(), iv.decodeHex())).buffer()
        dataUri.skip(dataUri.indexOf(','.code.toByte()) + 1)
        val image = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(dataUri.readByteArray())
        return response.newBuilder().body(image.toResponseBody("image/jpeg".toMediaType())).build()
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = client.get("$API_URL/rank", Fetch.XHR).parseAs<DataDto<RankingDto>>().data.toMangasPage()

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(page, "book", emptyMap())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = if (query.isNotBlank()) {
        // The site also has novels, of subtype 2
        getMangaList(page, "search/page", mapOf("keyword" to query.trim(), "subtype" to "1"))
    } else {
        getMangaList(
            page,
            "book",
            buildMap {
                filters.firstInstanceOrNull<GenreFilter>()?.selected?.let { put("type", it) }
                if (filters.firstInstanceOrNull<CompletedFilter>()?.state == true) put("is_end", "1")
            },
        )
    }

    private suspend fun getMangaList(page: Int, route: String, parameters: Map<String, String>): MangasPage {
        val url = "$API_URL/$route".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("rows_per_page", "30")
        parameters.forEach { (key, value) -> url.addQueryParameter(key, value) }
        return client.get(url.build(), Fetch.XHR).parseAs<DataDto<MangaListDto>>().data.toMangasPage(page)
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/comics/${manga.url}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.topPrivateDomain() != baseUrl.toHttpUrl().topPrivateDomain() || url.pathSegments[0] != "comics") return null
        val id = url.pathSegments.getOrNull(1)?.takeIf { it.toIntOrNull() != null } ?: return null
        return getMangaUpdate(SManga(url = id, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) getMangaDetails(manga.url) else manga },
        chapters = { if (fetchChapters) getChapterList(manga.url) else chapters },
    )

    private suspend fun getMangaDetails(id: String): SManga = client.get("$API_URL/book/info/$id", Fetch.XHR)
        .parseAs<DataDto<MangaDetailsDto>>()
        .data
        .toSManga(id)

    private suspend fun getChapterList(id: String): List<SChapter> = client.get("$API_URL/book/$id/chapter?page=1&rows_per_page=9999", Fetch.XHR)
        .parseAs<DataDto<ChapterListDto>>()
        .data
        .toSChapters(id)

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/comics/${chapter.memo.getString("comic")}/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get("$API_URL/book/${chapter.memo.getString("comic")}/chapter/${chapter.url}", Fetch.XHR)
        .parseAs<ChapterContentDto>()
        .toPages()

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$API_URL/book/type?type=1", Fetch.XHR)
        .parseAs<DataDto<List<GenreDto>>>()
        .data
        .map { it.name to it.id.toString() }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull(
            Filter.Header("關鍵字搜尋時不使用篩選"),
            data?.parseAs<List<Pair<String, String>>>()?.let { GenreFilter(it) },
            CompletedFilter(),
        ),
    )

    companion object {
        private const val API_URL = "https://mojoin-api.com/comics"
        private val KEY = "freereadingcomicstar".sha512()
    }
}
