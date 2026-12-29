package eu.kanade.tachiyomi.extension.ko.toptoon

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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getBoolean
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Element
import java.io.IOException
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

@Source
abstract class Toptoon : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::renewImageLink)
        .addNetworkInterceptor(::cacheCataloguePage)

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter()))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(SortFilter.LATEST)))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val conditions = filters.filterIsInstance<MangaFilter>()
        val sort = filters.firstInstanceOrNull<SortFilter>() ?: SortFilter()
        val mangas = getCatalogue()
            .filter { manga -> manga.matches(query) && conditions.all { it.matches(manga) } }
            .sortedWith(sort.comparator)
        return MangasPage(
            mangas.drop((page - 1) * PAGE_SIZE).take(PAGE_SIZE).map { it.toSManga() },
            page * PAGE_SIZE < mangas.size,
        )
    }

    // A single file of several megabytes, that the pages of the site filter and sort themselves
    private suspend fun getCatalogue(): List<MangaDto> {
        val page = client.get("$baseUrl/hashtag", Fetch.DOCUMENT).body.string()
        val url = CATALOGUE_REGEX.find(page)!!.groupValues[1]
        return client.get(url, Fetch.XHR, CATALOGUE_CACHE).parseAs<List<MangaDto>>().filterNot { it.isAdult }
    }

    // The page that links to the file is sent no-store
    private fun cacheCataloguePage(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (!response.isSuccessful || chain.request().url.encodedPath != "/hashtag") return response
        return response.newBuilder()
            .header("Cache-Control", "max-age=600")
            .removeHeader("Pragma")
            .build()
    }

    private suspend fun getManga(id: String): MangaDto = getCatalogue().find { it.id == id } ?: error("작품을 찾을 수 없습니다")

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/comic/ep_list/${manga.url}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "comic") return null
        val id = url.pathSegments.getOrNull(2) ?: return null
        return getMangaUpdate(SManga(url = id, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) getManga(manga.url).toSManga() else manga },
        chapters = { if (fetchChapters) getChapterList(manga.url) else chapters },
    )

    private suspend fun getChapterList(id: String): List<SChapter> = client.get("$baseUrl/comic/ep_list/$id", Fetch.DOCUMENT)
        .asJsoup()
        .select("a.episode-items")
        .map { it.toSChapter(id) }
        .asReversed()

    private fun Element.toSChapter(seriesId: String): SChapter {
        val id = attr("data-episode-id")
        val title = selectFirst(".ep_title")!!.text()
        val isFree = attr("data-pay-type") == "0"
        return SChapter(
            url = id,
            name = listOfNotNull(title, selectFirst(".ep_stitle")?.textOrNull()).joinToString(" - "),
            // The names count from 1 again in each season, unlike the ids
            number = if (title.startsWith("시즌")) id.toDoubleOrNull() else Double.NaN,
            dateUpload = DATE_FORMAT.tryParseDate(selectFirst(".ep_date")?.text(), ZoneId.of("Asia/Seoul")),
            thumbnail = SChapter.Thumbnail(selectFirst(".ep_thumb")!!.absUrl("data-bg"), 2.0),
            // Some free episodes are for members only
            contentAccess = if (isFree && attr("data-sign-on") == "0") SChapter.ContentAccess.Open else SChapter.ContentAccess.Locked,
            memo = buildJsonObject {
                put("series", seriesId)
                put("isFree", isFree)
            },
        )
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val catalogue = getCatalogue()
        val authors = catalogue.find { it.id == manga.url }?.authors.orEmpty()
        return catalogue
            .filter { it.id != manga.url && it.authors.any(authors::contains) }
            .map { it.toSManga() }
    }

    override fun getChapterUrl(chapter: SChapter): String = getChapterUrl(chapter.memo.getString("series"), chapter.url)

    private fun getChapterUrl(seriesId: String, chapterId: String) = "$baseUrl/comic/ep_view/$seriesId/$chapterId"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (!chapter.memo.getBoolean("isFree")) return emptyList()
        return getImages(chapter.memo.getString("series"), chapter.url).mapIndexed { index, image -> Page(index, imageUrl = image) }
    }

    private suspend fun getImages(seriesId: String, chapterId: String): List<String> {
        val document = client.get(getChapterUrl(seriesId, chapterId), Fetch.DOCUMENT).asJsoup()
        if (document.selectFirst("script:containsData(/auth/login/?redirect=)") != null) throw Exception("WebView에서 로그인하세요")
        return document.select("#viewerContentsWrap .document_img").mapIndexed { index, image ->
            // Only the first page is an <img>
            val url = image.absUrl("data-src").ifEmpty { image.absUrl("src") }
            "$url#$seriesId,$chapterId,$index"
        }
    }

    // The links of the images expire after a few minutes
    private fun renewImageLink(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (response.code != 403) return response
        val (seriesId, chapterId, index) = request.url.fragment?.split(",") ?: return response
        val image = getRenewedImages(seriesId, chapterId).getOrNull(index.toInt()) ?: return response
        response.close()
        return chain.proceed(request.newBuilder().url(image).build())
    }

    private var renewedImages: RenewedImages? = null

    @Synchronized
    private fun getRenewedImages(seriesId: String, chapterId: String): List<String> {
        renewedImages?.takeIf { it.seriesId == seriesId && it.chapterId == chapterId && it.readAt.elapsedNow() < 3.minutes }?.let { return it.images }
        val images = try {
            runBlocking { getImages(seriesId, chapterId) }
        } catch (e: Exception) {
            throw e as? IOException ?: IOException(e.message, e)
        }
        renewedImages = RenewedImages(seriesId, chapterId, images)
        return images
    }

    private class RenewedImages(val seriesId: String, val chapterId: String, val images: List<String>) {
        val readAt = TimeSource.Monotonic.markNow()
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = getCatalogue().flatMap { it.genres }.distinct().sorted().toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull<Filter<*>>(
            SortFilter(),
            data?.parseAs<List<String>>()?.let { GenreFilter(it) },
            StatusFilter(),
            DayFilter(),
        ),
    )

    companion object {
        private const val PAGE_SIZE = 30

        // Each version of the file has its own name
        private val CATALOGUE_CACHE = CacheControl.Builder().maxStale(1.days).build()
        private val CATALOGUE_REGEX = Regex("""fileUrl\s*:\s*'([^']+)'""")
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yy.MM.dd", Locale.ROOT)
    }
}
