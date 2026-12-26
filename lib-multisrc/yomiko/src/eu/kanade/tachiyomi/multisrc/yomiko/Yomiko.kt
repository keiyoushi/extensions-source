package eu.kanade.tachiyomi.multisrc.yomiko

import eu.kanade.tachiyomi.source.model.FilterList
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
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

abstract class Yomiko : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val mangas = client.get("$baseUrl/siralamalar/?rank_tab=views", Fetch.DOCUMENT).asJsoup()
            .select("li.ymk-rank-row")
            // Novels are text only
            .filter { it.selectFirst(".ymk-rank-format")?.text() != "Novel" }
            .map { it.toSManga("h2 a") }
        return MangasPage(mangas, false)
    }

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", FilterList())

    // The archive also has an "orderby" parameter, but answers it with 429
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/seriler/".toHttpUrl().newBuilder()
            .addQueryParameter("pg", page.toString())
            .addQueryParameter("q", query.trim())
            .apply { filters.filterIsInstance<OptionFilter>().forEach { addQueryParameter(it.parameter, it.selected) } }
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("article.ymk-card-view").map { it.toSManga("a.ymk-card-title-link") }
        return MangasPage(mangas, document.selectFirst("a.next.page-numbers") != null)
    }

    private fun Element.toSManga(linkSelector: String): SManga {
        val link = selectFirst(linkSelector)!!
        return SManga(url = getUrlWithoutDomain(link.absUrl("href")), title = link.text(), thumbnailUrl = selectFirst("img")?.cover())
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host.removePrefix("www.")) return null
        // Chapters sit at the root of the site and link to their series
        val seriesUrl = url.takeIf { it.pathSegments[0] == "manga" }
            ?: client.get(url, Fetch.DOCUMENT).asJsoup().selectFirst("a.ymk-ch-crumb-series")?.absUrl("href")?.toHttpUrl()
        val slug = seriesUrl?.pathSegments?.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return getMangaUpdate(SManga(url = "/manga/$slug/", title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(document.toSManga(manga.url), document.toSChapters())
    }

    private fun Document.toSManga(url: String): SManga {
        val hero = selectFirst(".ymk-series-hero-card")!!
        val title = hero.selectFirst("h1")!!
        val badges = title.previousElementSibling()!!
        val type = badges.selectFirst("span")?.text()
        return SManga(
            url = url,
            title = title.text(),
            altTitles = listOfNotNull(hero.selectFirst("h1 + div:has(i.fa-globe)")?.textOrNull()),
            thumbnailUrl = hero.selectFirst("img.ymk-card-poster-img")?.cover(),
            author = info("Yazar"),
            artist = info("Çizer"),
            status = when (selectFirst(".ymk-qm-item:has(.ymk-qm-label:contains(Durum)) .ymk-qm-value")?.text()) {
                "Devam Ediyor", "Yeni Başladı", "Güncel" -> SManga.Status.ONGOING
                "Tamamlandı" -> SManga.Status.COMPLETED
                "Ara Verildi", "Sezon Finali" -> SManga.Status.ON_HIATUS
                "Bırakıldı" -> SManga.Status.DROPPED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = comicTypeLanguage(type),
            rating = SManga.Rating.of(badges.selectFirst("span:has(> i.fa-star)")?.text()?.toDoubleOrNull(), max = 10),
            description = MarkdownDescription.Builder()
                .description(selectFirst(".ymk-series-synopsis-content"))
                .build(),
            genres = (listOfNotNull(type) + select(".ymk-series-genre-pill span").eachText()).distinct(),
            extraInfo = listOf(
                // The year comes with the status: "2022 • Tamamlandı"
                SManga.ExtraInfo("Yayın Yılı", info("Yayın Yılı")?.substringBefore(" •")),
                SManga.ExtraInfo("Fansub", info("Fansub")?.removeSuffix(" →")),
            ),
            stats = SManga.Stats(
                views = selectFirst("#ymkSeriesTotalViewsBadge")?.count(),
                followers = selectFirst("#ymkFollowCount")?.count(),
            ),
        )
    }

    // An empty field shows "Belirtilmedi" (not specified) or a dash
    private fun Document.info(label: String) = selectFirst("#ymkSeriesTab-info span:containsOwn($label) + *")
        ?.textOrNull()?.takeUnless { it == "Belirtilmedi" || it == "\u2014" }

    // Numbers are written 52.144
    private fun Element.count() = text().filter(Char::isDigit).toLongOrNull()

    private fun Document.toSChapters() = select("#ymkSeriesChapterListContainer a.ymk-chapter-item").map { item ->
        val label = item.selectFirst(".ymk-ch-num-label")!!
        val name = label.text()
        val title = item.selectFirst(".ymk-ch-read-pill + span")?.text()?.removePrefix("\u2014 ")
        SChapter(
            url = getUrlWithoutDomain(item.absUrl("href")),
            // Some labels already end with the title: "Bölüm 45-Sezon Finali"
            name = if (title == null || title in name) name else "$name - $title",
            number = item.attr("data-ch-num").toDoubleOrNull() ?: Double.NaN,
            dateUpload = parseAge(label.parent()!!.nextElementSibling()?.text()),
        )
    }

    // Chapters only carry their age ("3 hafta önce")
    private fun parseAge(age: String?): Long {
        val (count, unit) = AGE.find(age.orEmpty())?.destructured ?: return 0L
        return ZonedDateTime.now().minus(count.toLong(), AGE_UNITS.getValue(unit)).toInstant().toEpochMilli()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("#ymkReaderPages img.ymk-chapter-img")
        .mapIndexed { index, img -> Page(index, imageUrl = img.attrOrNull("data-src") ?: img.absUrl("src")) }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/seriler/", Fetch.DOCUMENT).asJsoup()
        .select("select[name=genre] option")
        .map { GenreDto(it.text(), it.attr("value")) }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = getFilters(data?.parseAs<List<GenreDto>>())

    // LiteSpeed lazy-loads covers: src may be a placeholder, so pick the widest srcset candidate
    private fun Element.cover(): String? = (attrOrNull("data-srcset") ?: attrOrNull("srcset"))
        ?.split(", ")?.maxByOrNull { it.substringAfterLast(' ').removeSuffix("w").toIntOrNull() ?: 0 }?.substringBefore(' ')
        ?: attrOrNull("data-src")
        ?: absUrl("src")

    companion object {
        private val AGE_UNITS = mapOf(
            "saniye" to ChronoUnit.SECONDS,
            "dakika" to ChronoUnit.MINUTES,
            "saat" to ChronoUnit.HOURS,
            "gün" to ChronoUnit.DAYS,
            "hafta" to ChronoUnit.WEEKS,
            "ay" to ChronoUnit.MONTHS,
            "yıl" to ChronoUnit.YEARS,
        )
        private val AGE = Regex("""(\d+) (${AGE_UNITS.keys.joinToString("|")})""")
    }
}
