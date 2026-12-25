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
import java.io.IOException
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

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
        val url = if (query.isNotBlank()) {
            "$baseUrl/search.php".toHttpUrl().newBuilder()
                .addQueryParameter("keyword", query.trim())
                .build()
        } else {
            "$baseUrl/mlist.php".toHttpUrl().newBuilder().apply {
                filters.filterIsInstance<UriPartFilter>().forEach { addQueryParameter(it.param, it.value) }
            }.build()
        }
        // Lists hold at most a few hundred entries, on one page
        val mangas = client.get(url, Fetch.DOCUMENT).asJsoup()
            .select(".fmans_webtoon-list li a[href*=mview1.php]")
            .map { link ->
                SManga.create().apply {
                    this.url = link.absUrl("href").toHttpUrl().queryParameter("id")!!
                    // Titles carry a hidden suffix in a span
                    title = link.selectFirst(".fmans_subject")!!.ownText()
                    thumbnailUrl = link.selectFirst("img")?.absUrl("data-original")
                }
            }
        return MangasPage(mangas, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (fronts.none { it.nameWithoutNumber() == url.nameWithoutNumber() }) return null
        val id = url.queryParameter("id")?.takeIf { it.all(Char::isDigit) } ?: return null
        val seriesId = when (url.pathSegments.lastOrNull()) {
            "mview1.php" -> id
            "mview2.php" -> client.get("$baseUrl/mview2.php?id=$id", Fetch.DOCUMENT).asJsoup().selectFirst("#cookies_toonnum")?.attr("value") ?: return null
            else -> return null
        }
        val manga = SManga.create().apply { this.url = seriesId }
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    private fun HttpUrl.nameWithoutNumber() = host.filterNot(Char::isDigit)

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/mview1.php?id=${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseDetails(manga.url, document), parseChapters(document))
    }

    private fun parseDetails(id: String, document: Document): SManga = SManga.create().apply {
        val info = document.selectFirst(".fmans_text-box")!!
        url = id
        title = info.selectFirst("h1")!!.ownText()
        thumbnailUrl = document.selectFirst(".fmans_img-box img")?.absUrl("src")
        description = MarkdownDescription.Builder()
            .description(info.selectFirst(".fmans_txt")?.text()?.takeIf { it != title })
            .build()
        genres = info.selectFirst(".fmans_sub")?.ownText()
            ?.split('/')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }.orEmpty()
    }

    private fun parseChapters(document: Document): List<SChapter> = document.select(".fmans_webtoon-bbs-list li a[href*=mview2.php]").map { link ->
        SChapter.create().apply {
            url = link.absUrl("href").toHttpUrl().queryParameter("id")!!
            name = link.selectFirst(".fmans_subject")!!.ownText()
            dateUpload = dateFormat.tryParseDate(link.selectFirst(".fmans_date")?.text(), KOREA_ZONE)
        }
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/mview2.php?id=${chapter.url}"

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
    }
}
