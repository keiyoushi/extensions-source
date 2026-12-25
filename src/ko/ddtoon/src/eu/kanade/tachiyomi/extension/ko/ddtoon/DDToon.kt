package eu.kanade.tachiyomi.extension.ko.ddtoon

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.MirrorPreferences
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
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

@Source
abstract class DDToon : KeiSource() {

    private val fronts get() = (fetchableBaseUrl as MirrorPreferences).mirrors.map { it.second.toHttpUrl() }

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

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(popular = true)))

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
            .select(".fmans_webtoon-list li a[href*=mview1.php]")
            .map { link ->
                val genres = link.selectFirst(".fmans_subject + p").toGenres()
                SManga(
                    url = link.absUrl("href").toHttpUrl().queryParameter("id")!!,
                    // Titles carry a hidden suffix in a span
                    title = link.selectFirst(".fmans_subject")!!.ownText(),
                    thumbnailUrl = link.selectFirst("img")?.absUrl("data-original"),
                    status = if (link.selectFirst(".fmans_badge")?.text() == "완결") SManga.Status.COMPLETED else SManga.Status.ONGOING,
                    contentRating = genres.toContentRating(),
                    genres = genres,
                )
            }
        return MangasPage(mangas, false)
    }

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

    private fun parseDetails(manga: SManga, document: Document): SManga {
        val info = document.selectFirst(".fmans_text-box")!!
        val title = info.selectFirst("h1")!!.ownText()
        val genres = info.selectFirst(".fmans_sub").toGenres()
        return SManga(
            url = manga.url,
            title = title,
            thumbnailUrl = document.selectFirst(".fmans_img-box img")?.absUrl("src"),
            // Only the lists tell a completed series
            status = manga.status,
            contentRating = genres.toContentRating(),
            description = MarkdownDescription.Builder()
                .description(info.selectFirst(".fmans_txt")?.text()?.takeIf { it != title })
                .build(),
            genres = genres,
        )
    }

    private fun Element?.toGenres() = this?.ownText()?.split('/')?.map(String::trim)?.filter(String::isNotEmpty).orEmpty()

    private fun List<String>.toContentRating() = if ("성인" in this) SManga.ContentRating.Adults else null

    private fun parseChapters(document: Document): List<SChapter> {
        // A season or a side story often starts over at 1: its numbers go on from the highest so far
        var highest = 0.0
        var offset = 0.0
        return document.select(".fmans_webtoon-bbs-list li a[href*=mview2.php]").asReversed().map { link ->
            val name = link.selectFirst(".fmans_subject")!!.ownText()
            val number = EPISODE.find(name)?.groupValues?.get(1)?.toDouble()?.let { number ->
                if (number <= 1 && highest - offset > 1) offset = highest
                // Some then go back to counting from the first season
                listOf(number, number + offset).minBy { abs(it - highest - 1) }
            }
            if (number != null) highest = max(highest, number)
            SChapter(
                url = link.absUrl("href").toHttpUrl().queryParameter("id")!!,
                name = name,
                volume = VOLUME.find(name)?.groupValues?.get(1)?.toInt(),
                number = number ?: Double.NaN,
                dateUpload = dateFormat.tryParseDate(link.selectFirst(".fmans_date")?.text(), KOREA_ZONE),
            )
        }.asReversed()
    }

    override fun getChapterUrl(chapter: SChapter): String = getPageUrl("mview2.php", chapter.url)

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select(".fmans_image-view img[data-original]").mapIndexed { i, img ->
            Page(i, imageUrl = img.absUrl("data-original"))
        }
    }

    override fun getFilterList(data: JsonElement?): FilterList = getFilters()

    companion object {
        private val KOREA_ZONE = ZoneId.of("Asia/Seoul")
        private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)
        private val EPISODE = Regex("""(\d+(?:\.\d+)?)[\s-]*화""")
        private val VOLUME = Regex("""(\d+)\s*권""")
    }
}
