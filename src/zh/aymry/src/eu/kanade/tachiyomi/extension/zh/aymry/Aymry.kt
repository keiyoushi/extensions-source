package eu.kanade.tachiyomi.extension.zh.aymry

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.setMobileUserAgent
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getString
import keiyoushi.utils.tryParseDateTime
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.CookieJar
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class Aymry : KeiSource() {

    // Desktop browsers get a captcha
    override fun Headers.Builder.configureHeaders() = setMobileUserAgent()

    // The site allows one search every ten minutes per session
    private val searchClient by lazy { client.newBuilder().cookieJar(CookieJar.NO_COOKIES).build() }

    // The rankings have no covers, unlike the home page
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val mangas = client.get("$baseUrl/", Fetch.DOCUMENT).asJsoup().toSMangas(".card a", ".card-title")
        return MangasPage(mangas.distinctBy { it.url }, false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(page, "3")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isBlank()) return getMangaList(page, filters.firstInstanceOrNull<StatusFilter>()?.selected ?: "3")

        val url = "$baseUrl/search".toHttpUrl().newBuilder().addQueryParameter("searchkey", query.trim()).build()
        return MangasPage(searchClient.get(url, Fetch.DOCUMENT).asJsoup().toSMangas(".comic-item a", ".title"), false)
    }

    private suspend fun getMangaList(page: Int, status: String): MangasPage {
        val mangas = client.get("$baseUrl/lists/9/全部/$status/$page.html", Fetch.DOCUMENT).asJsoup().toSMangas(".comic-item a", ".title")
        return MangasPage(mangas, mangas.size == PAGE_SIZE)
    }

    private fun Document.toSMangas(cards: String, title: String) = select(cards).map { card ->
        SManga(
            url = card.attr("href").removePrefix("/book/").removeSuffix("/"),
            title = card.selectFirst(title)!!.text(),
            thumbnailUrl = card.selectFirst("img")?.absUrl("src"),
        )
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/book/${manga.url}/"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val id = url.pathSegments.getOrNull(1)?.toIntOrNull() ?: return null
        return getMangaUpdate(SManga(url = id.toString(), title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(document.toSManga(manga.url), document.toSChapters(manga.url))
    }

    private fun Document.toSManga(id: String) = SManga(
        url = id,
        title = selectFirst("#js_comic-title")!!.text(),
        thumbnailUrl = selectFirst(".book-cover img")?.absUrl("src"),
        author = selectFirst(".book-name .author")?.text()?.split(',', '|')?.joinToString { it.trim() },
        status = when (selectFirst(".book-cover .origin")?.text()) {
            "连载" -> SManga.Status.ONGOING
            "完结" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        },
        description = MarkdownDescription.Builder().description(selectFirst("#js_desc_content"), keepNewlines = true).build(),
        genres = select(".types a.type").eachText(),
    )

    // Some series are listed from the newest chapter and others from the oldest, but the ids always follow the reading order.
    // The site only dates the last update of the series
    private fun Document.toSChapters(mangaId: String): List<SChapter> {
        val updated = DATE_FORMAT.tryParseDateTime(selectFirst(".update_time")?.text(), ZONE)
        return select("a.comic-chapter-link")
            .sortedByDescending { it.absUrl("href").toHttpUrl().pathSegments.last().removeSuffix(".html").toInt() }
            .mapIndexed { index, link ->
                SChapter(
                    url = link.absUrl("href").toHttpUrl().pathSegments.last().removeSuffix(".html"),
                    name = link.text(),
                    dateUpload = if (index == 0) updated else 0L,
                    memo = buildJsonObject { put("manga", mangaId) },
                )
            }
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/chapter/${chapter.memo.getString("manga")}/${chapter.url}.html"

    // Each page of the reader has "num" of the "count" images of the chapter
    override suspend fun getPageList(chapter: SChapter): List<Page> = coroutineScope {
        val reader = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val (size, count) = IMAGE_COUNT.find(reader.selectFirst("script:containsData(var read)")!!.data())!!.destructured
        val others = (2..(count.toInt() + size.toInt() - 1) / size.toInt())
            .map { async { client.get("${getChapterUrl(chapter).removeSuffix(".html")}_$it.html", Fetch.DOCUMENT).asJsoup() } }
            .awaitAll()
        (listOf(reader) + others)
            .flatMap { it.select(".acgn-reader-chapter__item img[src^=http]") }
            .mapIndexed { index, image -> Page(index, imageUrl = image.attr("src")) }
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        Filter.Header("关键词搜索时不使用筛选"),
        StatusFilter(),
    )

    companion object {
        private const val PAGE_SIZE = 48
        private val IMAGE_COUNT = """num:'(\d+)',count:'(\d+)'""".toRegex()
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
        private val ZONE = ZoneId.of("Asia/Shanghai")
    }
}
