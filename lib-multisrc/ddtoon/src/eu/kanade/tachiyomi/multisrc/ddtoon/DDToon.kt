package eu.kanade.tachiyomi.multisrc.ddtoon

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.MirrorPreferences
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.tryParseDate
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

abstract class DDToon : KeiSource() {

    // Every mirror when the base url lists several, else the one custom url
    private val fronts: List<HttpUrl>
        get() = (fetchableBaseUrl as? MirrorPreferences)?.mirrors?.map { it.second.toHttpUrl() }
            ?: listOf(baseUrl.toHttpUrl())

    // The number in each front's domain goes up with each move, and its old domains redirect to the current one.
    // Networks can block one front and not the other: the blocked one keeps its address
    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> = coroutineScope {
        fronts.map { front ->
            async {
                try {
                    client.get(front, Fetch.DOCUMENT).use { it.request.url.toString() }
                } catch (_: IOException) {
                    front.toString()
                }
            }
        }.awaitAll()
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(popularSortFilter()))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
        if (query.isNotBlank()) {
            url.addPathSegment("search.php").addQueryParameter("keyword", query.trim())
        } else {
            url.addPathSegment("mlist.php")
            filters.filterIsInstance<UriPartFilter>().forEach { url.addQueryParameter(it.param, it.value) }
        }
        // Lists hold at most a few hundred entries, on one page
        val mangas = client.get(url.build(), Fetch.DOCUMENT).asJsoup()
            .select(mangaListSelector)
            .map(::mangaFromElement)
        return MangasPage(mangas, false)
    }

    protected abstract val mangaListSelector: String

    protected abstract fun mangaFromElement(element: Element): SManga

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (fronts.none { it.nameWithoutNumber() == url.nameWithoutNumber() }) return null
        val id = url.queryParameter("id") ?: return null
        val seriesId = when (url.pathSegments.last()) {
            "mview1.php" -> id
            "mview2.php" -> client.get(getPageUrl("mview2.php", id), Fetch.DOCUMENT).asJsoup().selectFirst("#cookies_toonnum")!!.attr("value")
            else -> return null
        }
        // An unknown id gives an empty page
        return getMangaUpdate(SManga(url = seriesId, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga().takeIf { it.title.isNotEmpty() }
    }

    private fun HttpUrl.nameWithoutNumber() = host.filterNot(Char::isDigit)

    private fun getPageUrl(page: String, id: String): String = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment(page)
        .addQueryParameter("id", id)
        .build().toString()

    override fun getMangaUrl(manga: SManga): String = getPageUrl("mview1.php", manga.url)

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseDetails(manga, document), parseChapters(document))
    }

    protected abstract fun parseDetails(manga: SManga, document: Document): SManga

    protected fun List<String>.toContentRating() = if ("성인" in this) SManga.ContentRating.Adults else null

    private fun parseChapters(document: Document): List<SChapter> {
        // A season or a side story often starts over at 1: its numbers go on from the highest so far
        var highest = 0.0
        var offset = 0.0
        return document.select(chapterListSelector).asReversed().map { link ->
            val name = link.selectFirst(chapterNameSelector)!!.ownText()
            val number = EPISODE.find(name)?.groupValues?.get(1)?.toDouble()?.let { number ->
                if (number <= 1 && highest - offset > 1) offset = highest
                // Some then go back to counting from the first season
                listOf(number, number + offset).minBy { abs(it - highest - 1) }
            }
            if (number != null) highest = max(highest, number)
            SChapter(
                url = link.absUrl("href").toHttpUrl().queryParameter("id")!!,
                name = name,
                volume = VOLUME.find(name)?.groupValues?.get(1)?.toIntOrNull(),
                number = number ?: Double.NaN,
                dateUpload = dateFormat.tryParseDate(link.selectFirst(chapterDateSelector)?.text(), KOREA_ZONE),
            )
        }.asReversed()
    }

    protected abstract val chapterListSelector: String
    protected abstract val chapterNameSelector: String
    protected abstract val chapterDateSelector: String

    override fun getChapterUrl(chapter: SChapter): String = getPageUrl("mview2.php", chapter.url)

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select(".fmans_image-view img[data-original]").mapIndexed { i, img ->
            Page(i, imageUrl = img.absUrl("data-original"))
        }
    }

    override fun getFilterList(data: JsonElement?): FilterList = getFilters()

    protected abstract fun getFilters(): FilterList

    protected abstract fun popularSortFilter(): UriPartFilter

    companion object {
        private val KOREA_ZONE = ZoneId.of("Asia/Seoul")
        private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)
        private val EPISODE = Regex("""(\d+(?:\.\d+)?)[\s-]*화""")
        private val VOLUME = Regex("""(\d+)\s*권""")
    }
}
