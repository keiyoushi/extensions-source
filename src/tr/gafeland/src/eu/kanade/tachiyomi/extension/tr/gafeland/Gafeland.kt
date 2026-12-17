package eu.kanade.tachiyomi.extension.tr.gafeland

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
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.firstInstance
import keiyoushi.utils.textOrNull
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.util.Calendar

@Source
abstract class Gafeland : KeiSource() {
    override val altTitlesHeading = "Alternatif isim"

    // The archive's sort and filter parameters (/seriler/?orderby=...) answer 429 after a few requests
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = client.get("$baseUrl/siralamalar/?rank_tab=views", Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("li.ymk-rank-row").map { row ->
            val link = row.selectFirst("h2 a")!!
            SManga(url = getUrlWithoutDomain(link.absUrl("href")), title = link.text(), thumbnailUrl = row.selectFirst("a.ymk-rank-cover img")?.cover())
        }
        return MangasPage(mangas, false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = archive("$baseUrl/manga/".toHttpUrl(), page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genre = filters.firstInstance<GenreFilter>().value
        val url = when {
            query.isNotBlank() -> "$baseUrl/".toHttpUrl().newBuilder().addQueryParameter("s", query.trim()).build()
            genre.isNotEmpty() -> "$baseUrl/genres/$genre/".toHttpUrl()
            else -> "$baseUrl/manga/".toHttpUrl()
        }
        return archive(url, page)
    }

    private suspend fun archive(url: HttpUrl, page: Int): MangasPage {
        val pageUrl = if (page > 1) url.newBuilder().addQueryParameter("pg", page.toString()).build() else url
        val document = client.get(pageUrl, Fetch.DOCUMENT).asJsoup()
        // Search lists a series once for every chapter that matches
        val mangas = document.select("article.ymk-card-view").map { card ->
            val link = card.selectFirst("a.ymk-card-title-link")!!
            SManga(url = getUrlWithoutDomain(link.absUrl("href")), title = link.text(), thumbnailUrl = card.selectFirst("img.ymk-card-poster-img")?.cover())
        }.distinctBy { it.url }
        return MangasPage(mangas, document.selectFirst("a.next.page-numbers") != null)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "manga") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return null
        val document = client.get("$baseUrl/manga/$slug/", Fetch.DOCUMENT).asJsoup()
        return parseManga(document, "/manga/$slug/")
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseManga(document, manga.url), parseChapters(document))
    }

    private fun parseManga(document: Document, url: String): SManga {
        val hero = document.selectFirst(".ymk-series-hero-card")!!
        val info = document.selectFirst("#ymkSeriesTab-info")
        val alternative = hero.selectFirst("h1 + div:has(i.fa-globe)")?.textOrNull()
        return SManga(
            url = url,
            title = hero.selectFirst("h1")!!.text(),
            thumbnailUrl = hero.selectFirst("img.ymk-card-poster-img")?.cover(),
            author = info?.infoValue("Yazar"),
            artist = info?.infoValue("Çizer"),
            status = parseStatus(document.selectFirst(".ymk-qm-item:has(.ymk-qm-label:contains(Durum)) .ymk-qm-value")?.text()),
            genres = document.select(".ymk-series-genre-pill span").map { it.text() },
            altTitles = listOfNotNull(alternative),
            description = MarkdownDescription.Builder()
                .description(document.selectFirst(".ymk-series-synopsis-content"))
                .build(),
        )
    }

    // The site writes "Belirtilmedi" (not specified) where it has no name
    private fun Element.infoValue(label: String): String? = selectFirst("div:has(> span:containsOwn($label)) > strong")
        ?.text()?.takeUnless { it == "Belirtilmedi" || it == "—" }

    private fun parseStatus(status: String?): SManga.Status = when (status) {
        "Devam Ediyor", "Yeni Başladı", "Güncel" -> SManga.Status.ONGOING
        "Tamamlandı" -> SManga.Status.COMPLETED
        "Ara Verildi", "Sezon Finali" -> SManga.Status.ON_HIATUS
        "Bırakıldı" -> SManga.Status.CANCELLED
        else -> SManga.Status.UNKNOWN
    }

    private fun parseChapters(document: Document): List<SChapter> = document.select("#ymkSeriesChapterListContainer a.ymk-chapter-item").map { item ->
        val title = item.attr("data-ch-title")
        val label = item.selectFirst(".ymk-ch-num-label")!!
        SChapter(
            url = getUrlWithoutDomain(item.absUrl("href")),
            name = if (title.isBlank()) label.text() else "${label.text()} - $title",
            chapterNumber = item.attr("data-ch-num").toFloatOrNull() ?: -1f,
            dateUpload = parseRelativeDate(label.parent()!!.nextElementSibling()?.text()),
        )
    }

    // Chapters only carry a relative age ("3 hafta önce")
    private fun parseRelativeDate(date: String?): Long {
        val match = RELATIVE_DATE.find(date ?: return 0L) ?: return 0L
        val amount = match.groupValues[1].toInt()
        val field = when (match.groupValues[2]) {
            "saniye" -> Calendar.SECOND
            "dakika" -> Calendar.MINUTE
            "saat" -> Calendar.HOUR
            "gün" -> Calendar.DAY_OF_MONTH
            "hafta" -> Calendar.WEEK_OF_YEAR
            "ay" -> Calendar.MONTH
            else -> Calendar.YEAR
        }
        return Calendar.getInstance().apply { add(field, -amount) }.timeInMillis
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("#ymkReaderPages img.ymk-chapter-img")
        .mapIndexed { i, img -> Page(i, imageUrl = img.attrOrNull("data-src") ?: img.absUrl("src")) }

    override fun getFilterList(data: JsonElement?) = getFilters()

    // LiteSpeed lazy-loads covers: src may be a placeholder, and srcset ends with the full-size cover
    private fun Element.cover(): String? = (attrOrNull("data-srcset") ?: attrOrNull("srcset"))
        ?.substringAfterLast(", ")?.substringBefore(' ')
        ?: attrOrNull("data-src")
        ?: absUrl("src")

    companion object {
        private val RELATIVE_DATE = Regex("""(\d+)\s+(saniye|dakika|saat|gün|hafta|ay|yıl)""")
    }
}
