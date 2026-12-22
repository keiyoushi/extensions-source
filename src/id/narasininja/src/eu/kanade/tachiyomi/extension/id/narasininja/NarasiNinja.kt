package eu.kanade.tachiyomi.extension.id.narasininja

import eu.kanade.tachiyomi.network.HttpException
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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class NarasiNinja : KeiSource() {

    // ======================== CSRF & Headers =================
    private var csrfToken: String? = null

    private suspend fun getCsrfToken(): String {
        csrfToken?.let { return it }

        val token = client.get("$baseUrl/komik", Fetch.DOCUMENT).asJsoup()
            .selectFirst("meta[name=csrf-token]")
            ?.attr("content")
            ?: throw Exception("CSRF token tidak ditemukan")

        csrfToken = token
        return token
    }

    private suspend fun filterHeaders(): Headers = headersBuilder()
        .add("X-CSRF-TOKEN", getCsrfToken())
        .add("X-Requested-With", "XMLHttpRequest")
        .set("Referer", "$baseUrl/komik")
        .build()

    private suspend fun postFilter(page: Int, body: FormBody): FilterResponse {
        val url = "$baseUrl/komik/filter?page=$page"
        var response = client.post(url, filterHeaders(), Fetch.XHR, body, ensureSuccess = false)
        if (response.code == 419) {
            response.close()
            csrfToken = null
            response = client.post(url, filterHeaders(), Fetch.XHR, body, ensureSuccess = false)
        }
        if (!response.isSuccessful) {
            val code = response.code
            response.close()
            throw HttpException(code)
        }
        return response.parseAs<FilterResponse>()
    }

    override val supportsLatest = false

    // ======================== Popular ========================
    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(OrderFilter()))

    // ======================== Latest =========================
    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    // ======================== Search =========================
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        var status = ""
        var type = ""
        var order = ""
        val genres = mutableListOf<String>()

        filters.forEach { filter ->
            when (filter) {
                is StatusFilter -> status = filter.selectedValue()
                is TypeFilter -> type = filter.selectedValue()
                is OrderFilter -> order = filter.selectedValue()
                is GenreFilter ->
                    filter.state
                        .filter { it.state }
                        .forEach { genres.add(it.value) }
                else -> {}
            }
        }

        val body = FormBody.Builder()
            .add("search", query)
            .add("status", status)
            .add("type", type)
            .add("order", order)
            .apply {
                genres.forEach { add("genre[]", it) }
            }
            .build()

        val result = postFilter(page, body)
        val mangas = result.data.map { it.toSManga(baseUrl) }
        val hasNextPage = result.meta.currentPage < result.meta.lastPage

        return MangasPage(mangas, hasNextPage)
    }

    // ======================== Details & Chapters =============
    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val details = mangaDetailsParse(document).apply { url = manga.url }
        val chapterList = chapterListParse(document)

        return SMangaUpdate(details, chapterList)
    }

    private fun mangaDetailsParse(document: Document): SManga = SManga.create().apply {
        title = document.selectFirst("h1.entry-title")?.text()
            ?: throw Exception("Judul komik tidak ditemukan")
        thumbnailUrl = document.selectFirst(".thumb img")?.attr("abs:src")
        description = document.selectFirst(".entry-content.entry-content-single p")?.text()
        status = document.selectFirst(".infotable tr:contains(Status) td:last-child")?.text().toStatus()
        genres = document.select(".seriestugenre a").map { it.text() }
        author = document.selectFirst(".infotable tr:contains(Author) td:last-child")
            ?.text().takeUnless { it.isNullOrBlank() || it == "-" }
        artist = document.selectFirst(".infotable tr:contains(Artist) td:last-child")
            ?.text().takeUnless { it.isNullOrBlank() || it == "-" }
        initialized = true
    }

    private val chapterNumberRegex = Regex("""(\d+)(?:[._-](\d+))?""")

    private fun parseChapterNumber(raw: String): Double {
        val match = chapterNumberRegex.find(raw.trim()) ?: return Double.NaN
        val major = match.groupValues[1].toIntOrNull() ?: return Double.NaN
        val minor = match.groupValues[2].toIntOrNull()
        return if (minor != null) {
            "$major.$minor".toDouble()
        } else {
            major.toDouble()
        }
    }

    private fun SChapter.sortNumber(): Double = number?.takeUnless { it.isNaN() } ?: Double.NEGATIVE_INFINITY

    private fun chapterListParse(document: Document): List<SChapter> {
        return document.select("#chapterlist li, .eplister li").mapNotNull { li ->
            val link = li.selectFirst("a") ?: return@mapNotNull null
            val nameText = li.selectFirst(".chapternum")?.text()?.ifEmpty { null }
                ?: link.text().ifEmpty { null }
                ?: return@mapNotNull null

            SChapter.create().apply {
                setUrlWithoutDomain(link.attr("abs:href"))
                name = nameText
                dateUpload = li.selectFirst(".chapterdate")?.text()
                    ?.let { dateFormat.tryParseDate(it, zoneJakarta) } ?: 0L
                number = parseChapterNumber(
                    li.attr("data-num").ifEmpty {
                        name.substringAfterLast(" ")
                    },
                )
            }
        }.distinctBy { it.url }
            .sortedByDescending { it.sortNumber() }
    }

    // ======================== Pages ==========================
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select("#readerarea img.ts-main-image, #readerarea img").mapNotNull { img ->
            img.attr("abs:src").ifEmpty { img.attr("abs:data-src") }.ifEmpty { null }
        }.distinct().mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }

    // ======================== Deep Link =======================
    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val baseHost = baseUrl.toHttpUrl().host.removePrefix("www.")
        if (!url.host.removePrefix("www.").equals(baseHost, ignoreCase = true)) return null

        val komikIdx = url.pathSegments.indexOf("komik")
        if (komikIdx == -1 || url.pathSegments.size < komikIdx + 2) return null

        val slug = url.pathSegments[komikIdx + 1]
        if (slug.isEmpty()) return null

        val manga = SManga.create().apply { this.url = "/komik/$slug" }
        return runCatching {
            getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
        }.getOrNull()
    }

    // ======================== Helpers & Filters ==============
    private val zoneJakarta = ZoneId.of("Asia/Jakarta")
    private val dateFormat = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US)

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        OrderFilter(),
        StatusFilter(),
        TypeFilter(),
        Filter.Separator(),
        GenreFilter(),
    )
}
