package eu.kanade.tachiyomi.extension.all.dokibl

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toMarkdown
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

@Source
abstract class DokiBL : KeiSource() {

    private val mangaUrlPrefix get() = if (lang == "id") "$baseUrl/komik-" else "$baseUrl/manga-"

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(page, mapOf("sort" to "views_day"))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(page, mapOf("sort" to "latest"))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val parameters = buildMap {
            put("q", query)
            filters.filterIsInstance<UrlFilter>().forEach { putAll(it.toParameters()) }
        }
        return getMangaList(page, parameters)
    }

    private suspend fun getMangaList(page: Int, parameters: Map<String, String>): MangasPage {
        val url = "$baseUrl/search".toHttpUrl().newBuilder().apply {
            parameters.toSortedMap()
                .apply { if (page > 1) put("page", page.toString()) }
                .filterValues { it.isNotEmpty() }
                .forEach { (name, value) -> addQueryParameter(name, value) }
        }.toString()
            // The site redirects unless the parameters are sorted, without page=1 and with plain commas
            .replace("%2C", ",")
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        // A text search also lists matches from the other language in a section of its own
        val mangas = document.select(".wrap > .grid > .card").map { card ->
            val link = card.selectFirst(".card-title a")!!
            SManga(
                url = storedUrl(link),
                title = link.text(),
                thumbnailUrl = card.selectFirst(".card-cover img")?.absUrl("src"),
            )
        }
        return MangasPage(mangas, document.selectFirst(".pager a[rel=next]") != null)
    }

    // BLKomik, the site's former name, had its entries at /manga/<slug>
    private fun storedUrl(link: Element): String {
        val url = link.absUrl("href")
        check(url.startsWith(mangaUrlPrefix)) { "Unexpected link: $url" }
        return STORED_URL_PREFIX + url.removePrefix(mangaUrlPrefix)
    }

    override fun getMangaUrl(manga: SManga) = mangaUrlPrefix + manga.url.removePrefix(STORED_URL_PREFIX)

    override fun getChapterUrl(chapter: SChapter) = mangaUrlPrefix + chapter.url.removePrefix(STORED_URL_PREFIX)

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val prefix = mangaUrlPrefix.toHttpUrl()
        if (url.host != prefix.host || !url.encodedPath.startsWith(prefix.encodedPath)) return null

        val slug = url.encodedPath.removePrefix(prefix.encodedPath).substringBefore("/")
        val manga = SManga(url = STORED_URL_PREFIX + slug, title = "")
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val updatedChapters = document.select(".ch-list > li > a").map(::parseChapter)
        // Chapters only have relative dates, so the newest gets the exact one of the series
        val lastUpdated = document.selectFirst(".meta-tbl th:matchesOwn(^(Last Updated|Terakhir Diperbarui)$) + td")
        updatedChapters.firstOrNull()?.dateUpload = dateFormat.tryParseDateTime(lastUpdated?.ownText(), dateZone)
        return SMangaUpdate(parseDetails(document, manga), updatedChapters)
    }

    private fun parseDetails(document: Document, manga: SManga): SManga = SManga(
        url = manga.url,
        title = document.selectFirst(".info-main h1")!!.text(),
        altTitles = listOfNotNull(document.selectFirst(".info-main .alt")?.text()),
        thumbnailUrl = document.selectFirst(".info-cover img")?.absUrl("src"),
        author = document.selectCredits("Writer|Penulis"),
        artist = document.selectCredits("Illustrator|Ilustrator"),
        status = when (document.selectFirst(".meta-tbl th:containsOwn(Status) + td")?.text()) {
            "Ongoing" -> SManga.Status.ONGOING
            "Completed", "Tamat" -> SManga.Status.COMPLETED
            "Hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        rating = SManga.Rating.of(
            value = document.selectFirst("[data-rating-avg]")?.text()?.toDoubleOrNull(),
            max = 5,
            votes = document.selectFirst("[data-rating-count]")?.text()?.toIntOrNull(),
        ),
        description = document.selectFirst(".desc")?.toMarkdown(),
        genres = document.select(".info-genres a").map { it.text() },
        extraInfo = buildList {
            document.selectFirst(".meta-tbl tr:has(th:matchesOwn(^(Year|Tahun)$))")?.let { row ->
                add(SManga.ExtraInfo(row.selectFirst("th")!!.text(), row.selectFirst("td")?.text()))
            }
            // Without characters the site shows a placeholder card, which isn't a link
            document.selectFirst("#characters:has(a.char-card)")?.let { section ->
                val names = section.select(".char-name").map { it.text() }
                add(SManga.ExtraInfo(section.selectFirst("h2")!!.ownText(), names))
            }
        },
        stats = SManga.Stats(
            views = document.selectFirst(".info-stats [title=Reads], .info-stats [title=Dibaca]")?.text()?.parseCount(),
            followers = document.selectFirst(".info-stats [title=Bookmark]")?.text()?.parseCount(),
        ),
    )

    private fun Document.selectCredits(label: String) = select(".meta-tbl th:matchesOwn(^($label)$) + td .au-item > span:last-child")
        .joinToString { it.text() }
        .ifEmpty { null }

    private fun parseChapter(link: Element) = SChapter(
        url = storedUrl(link),
        name = link.selectFirst(".ch-name")!!.text(),
        dateUpload = parseRelativeDate(link.selectFirst("time")?.text()),
        note = link.selectFirst(".ch-note")?.text(),
    )

    private fun parseRelativeDate(date: String?): Long {
        val amount = date?.substringBefore(" ")?.toLongOrNull() ?: return 0L
        val unit = when (date.substringAfter(" ").removeSuffix("s")) {
            "minute", "menit" -> ChronoUnit.MINUTES
            "hour", "jam" -> ChronoUnit.HOURS
            "day", "hari" -> ChronoUnit.DAYS
            "week", "minggu" -> ChronoUnit.WEEKS
            "month", "bulan" -> ChronoUnit.MONTHS
            "year", "tahun" -> ChronoUnit.YEARS
            else -> return 0L
        }
        return ZonedDateTime.now().minus(amount, unit).toInstant().toEpochMilli()
    }

    override val supportsRelatedMangas = true

    // The "Recommended" list of the series page
    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select(".side .rank > li")
        .map { item ->
            val link = item.selectFirst(".rank-title")!!
            SManga(
                url = storedUrl(link),
                title = link.text(),
                thumbnailUrl = item.selectFirst(".rank-img img")?.absUrl("src"),
            )
        }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select(".page-chapter img")
        .mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("src")) }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/search", Fetch.DOCUMENT).asJsoup()
        .selectFirst("form.filter")!!
        .toFilterData()
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = data?.parseAs<FilterData>()?.toFilterList() ?: FilterList()

    companion object {
        private const val STORED_URL_PREFIX = "/manga/"
        private val dateFormat = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm", Locale.ROOT)
        private val dateZone = ZoneId.of("Asia/Jakarta")
    }
}
