package eu.kanade.tachiyomi.multisrc.spoilerplus

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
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
import keiyoushi.utils.decodeHex
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.tryParseDate
import keiyoushi.utils.xor
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.net.URLDecoder
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

abstract class SpoilerPlus : KeiSource() {

    protected val titleSuffix = " Raw Free"

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(ImageInterceptor())

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(rankingUrl(page))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val term = filters.filterIsInstance<TermFilter>().firstNotNullOfOrNull { filter -> filter.selected?.let { filter.path to it } }
        val url = when {
            query.isNotEmpty() -> baseUrl.toHttpUrl().newBuilder()
                .addQueryParameter("s", query)
                .apply { if (page > 1) addQueryParameter("page", page.toString()) }
                .build()
            else -> listUrl(page, term)
        }
        return getMangaList(url)
    }

    override fun getChapterUrl(chapter: SChapter): String = baseUrl.toHttpUrl().newBuilder()
        .addPathSegments(chapter.url)
        .addPathSegment("")
        .build()
        .toString()

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val slug = slugFromUrl(url) ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            if (fetchDetails) parseDetails(document, manga.url) else manga,
            if (fetchChapters) parseChapters(document) else chapters,
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val script = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup().selectFirst("script:containsData(window.MangaId)")!!.data()
        val body = ChapterImagesRequest(
            mangaId = MANGA_ID_REGEX.find(script)!!.groupValues[1].toInt(),
            number = CHAPTER_NUMBER_REGEX.find(script)!!.groupValues[1].parseAs<JsonPrimitive>(),
        ).toJsonRequestBody()
        val images = client.post(baseUrl.toHttpUrl().resolve("/api/v1/get/c")!!, Fetch.XHR.from(chapterUrl), body).parseAs<ChapterImagesDto>()

        // Hex strings XORed with the XOR of the host's char codes
        val key = baseUrl.toHttpUrl().host.fold(0) { acc, char -> acc xor char.code }
        fun String.decode() = decodeHex().xor(key).decodeToString()
        val imageBase = images.imageBase.decode().toHttpUrl()
        // Older chapters come without a cell order and are not shuffled
        val cellOrder = images.cellOrder.takeIf { it.isNotEmpty() }?.decode()
        return images.paths.mapIndexed { index, path ->
            Page(index, imageUrl = imageBase.resolve(path)!!.newBuilder().fragment(cellOrder).build().toString())
        }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = coroutineScope {
        val (genres, tags) = listOf("sitemap-genre.xml", "sitemap-tag.xml")
            .map { file -> async { fetchSitemapTerms(file) } }
            .map { it.await() }
        FilterData(genres, tags).toJsonElement()
    }

    private suspend fun fetchSitemapTerms(file: String): List<Pair<String, String>> = client.get(baseUrl.toHttpUrl().resolve("/$file")!!, Fetch.DOCUMENT)
        .asJsoup(Parser.xmlParser())
        .select("loc")
        .map { loc ->
            val segment = loc.text().toHttpUrl().encodedPathSegments[1]
            URLDecoder.decode(segment, Charsets.UTF_8.name()) to segment
        }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filterData = data?.parseAs<FilterData>() ?: return FilterList()
        return FilterList(
            Filter.Header("テキスト検索ではジャンルとタグは無視されます"),
            TermFilter("ジャンル", "genre", filterData.genres),
            TermFilter("タグ", "tag", filterData.tags),
        )
    }

    protected fun rankingUrl(page: Int): HttpUrl = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment("ranking")
        .apply { if (page > 1) addPathSegment(page.toString()) }
        .addPathSegment("")
        .build()

    protected suspend fun getMangaList(url: HttpUrl): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select(mangaListSelector).map { it.toSManga() }
        return MangasPage(mangas, mangas.isNotEmpty() && document.selectFirst("a[rel=next]") != null)
    }

    protected fun parseDate(text: String?): Long {
        text ?: return 0L
        val relative = RELATIVE_DATE_REGEX.find(text)
            ?: return DATE_FORMAT.tryParseDate(text, ZONE)
        val (amount, unit) = relative.destructured
        return ZonedDateTime.now(ZONE).minus(amount.toLong(), DATE_UNITS.getValue(unit)).toInstant().toEpochMilli()
    }

    protected abstract val mangaListSelector: String

    protected abstract fun Element.toSManga(): SManga

    protected abstract fun slugFromUrl(url: HttpUrl): String?

    protected abstract fun listUrl(page: Int, term: Pair<String, String>?): HttpUrl

    protected abstract fun parseDetails(document: Document, slug: String): SManga

    protected abstract fun parseChapters(document: Document): List<SChapter>

    companion object {
        private val MANGA_ID_REGEX = Regex("""window\.MangaId\s*=\s*(\d+)""")
        private val CHAPTER_NUMBER_REGEX = Regex("""window\.CNumber\s*=\s*([\d.]+)""")
        private val RELATIVE_DATE_REGEX = Regex("""(\d+)\s*(秒|分|時間|日|週間|ヶ月|年)前""")

        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy年MM月dd日", Locale.ROOT)
        private val ZONE = ZoneId.of("Asia/Tokyo")

        private val DATE_UNITS = mapOf(
            "秒" to ChronoUnit.SECONDS,
            "分" to ChronoUnit.MINUTES,
            "時間" to ChronoUnit.HOURS,
            "日" to ChronoUnit.DAYS,
            "週間" to ChronoUnit.WEEKS,
            "ヶ月" to ChronoUnit.MONTHS,
            "年" to ChronoUnit.YEARS,
        )
    }
}
