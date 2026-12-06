package eu.kanade.tachiyomi.extension.en.readhorimiyaonline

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
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import org.jsoup.nodes.Document
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class ReadHorimiyaOnline : KeiSource() {
    override val supportsLatest = false

    // ========================= Popular =========================
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val response = client.get(baseUrl, Fetch.DOCUMENT)
        return MangasPage(listOf(parseMangaDetails(response.asJsoup())), false)
    }

    // ========================= Latest =========================
    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    // ========================= Search =========================
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val response = client.get(baseUrl, Fetch.DOCUMENT)
        return MangasPage(listOf(parseMangaDetails(response.asJsoup())), false)
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList()

    // ========================= Details =========================
    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val baseHost = baseUrl.substringAfter("://").substringBefore("/")
        if (url.host != baseHost) return null
        val response = client.get(baseUrl, Fetch.DOCUMENT)
        return parseMangaDetails(response.asJsoup())
    }

    // ========================= Chapters + Update =========================
    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val response = client.get(baseUrl, Fetch.DOCUMENT)
        val document = response.asJsoup()
        return SMangaUpdate(
            manga = parseMangaDetails(document),
            chapters = parseChapterList(document),
        )
    }

    private fun parseChapterList(document: Document): List<SChapter> = document.select("div#chapter-list a.chapter-list-item").map { element ->
        SChapter.create().apply {
            name = element.selectFirst("span.chapter-name")?.text() ?: element.text()
            dateUpload = DATE_FORMATTER.tryParseDate(element.selectFirst("span.chapter-date")?.text())
            setUrlWithoutDomain(element.absUrl("href"))
        }
    }

    // ========================= Pages =========================
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val response = client.get(baseUrl + chapter.url, Fetch.DOCUMENT)
        return parsePageList(response.asJsoup())
    }

    private fun parsePageList(document: Document): List<Page> = document.select("div.images-container img").mapIndexed { i, img ->
        Page(i, "", img.absUrl("src"))
    }

    // ========================= Helpers =========================
    private fun parseMangaDetails(doc: Document): SManga = SManga.create().apply {
        title = "Horimiya"
        url = "/"
        thumbnailUrl = doc.selectFirst("img.manga-thumb")?.absUrl("src")
        description = doc.selectFirst("span.desc")?.text()
        genre = doc.select("span.genre-list-item").eachText().joinToString()
        author = metaValue(doc, "Author(s)")
        artist = metaValue(doc, "Artist(s)")
        status = when (metaValue(doc, "Status")?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
    }

    private fun metaValue(doc: Document, label: String): String? = doc.select("div.extra-manga-info-left p")
        .find { it.text().startsWith(label, ignoreCase = true) }
        ?.selectFirst("span")
        ?.text()

    companion object {
        private val DATE_FORMATTER = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)
    }
}
