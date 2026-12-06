package eu.kanade.tachiyomi.extension.en.mangayi

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.tryParseDate
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class MangaYi : KeiSource() {

    override val supportsLatest = false

    override fun OkHttpClient.Builder.configureClient() = rateLimit(2)

    // ============================== Popular ==============================

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val payload = SearchRequestDto(p = page, t = 1)
        return fetchMangasPage(payload, page)
    }

    // ============================== Latest ===============================

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    // ============================== Search ===============================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val payload = SearchRequestDto(p = page, s = query)
        return fetchMangasPage(payload, page)
    }

    private suspend fun fetchMangasPage(payload: SearchRequestDto, page: Int): MangasPage {
        val response = client.post("$baseUrl/api/search", Fetch.XHR, payload.toJsonRequestBody())
        val dto = response.parseAs<SearchResponseDto>()

        pageSize = maxOf(pageSize, dto.results.size)

        val mangas = dto.results.map { it.toSManga() }
        val hasNextPage = page * pageSize < dto.total
        return MangasPage(mangas, hasNextPage)
    }

    // ============================== Updates ==============================

    override suspend fun getMangaUpdate(manga: SManga, chapters: List<SChapter>, fetchDetails: Boolean, fetchChapters: Boolean): SMangaUpdate {
        val document = client.get("$baseUrl/read/${manga.url}/", Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseMangaDetails(document), parseChapterList(document))
    }

    private fun parseMangaDetails(document: Document): SManga = SManga.create().apply {
        title = document.selectFirst("h1.m-title")!!.text()
        author = document.selectFirst(".m-authors")?.text()
        description = document.select(".m-summary p").joinToString("\n") { it.text() }
        genre = document.select(".m-genres .pill").joinToString { it.text() }
        status = document.selectFirst(".m-stat:contains(Status) .value")?.text().parseStatus()
        thumbnailUrl = document.selectFirst(".cover-wrap img.cover-image")?.attr("abs:src")
    }

    private fun parseChapterList(document: Document): List<SChapter> {
        val chapters = document.select("div.chapters-list a.c:not(.unreleased)")
        return chapters.map { element ->
            SChapter.create().apply {
                setUrlWithoutDomain(element.absUrl("href"))
                name = element.selectFirst(".t")!!.text()
                dateUpload = dateFormat.tryParseDate(element.selectFirst(".chapter-d")?.text())
            }
        }
    }

    private fun String?.parseStatus(): SManga.Status = when (this?.lowercase()) {
        "ongoing" -> SManga.Status.ONGOING
        "completed" -> SManga.Status.COMPLETED
        "hiatus", "on hiatus" -> SManga.Status.ON_HIATUS
        "cancelled" -> SManga.Status.CANCELLED
        else -> SManga.Status.UNKNOWN
    }

    // =============================== Pages ===============================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select("div.c-images img").mapIndexed { index, img ->
            Page(index, imageUrl = img.attr("abs:src"))
        }
    }

    // ============================= Utilities =============================

    private var pageSize = 24

    companion object {
        private val dateFormat = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH).withZone(ZoneId.of("UTC"))
    }
}
