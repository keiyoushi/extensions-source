package eu.kanade.tachiyomi.extension.en.underdogsscans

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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZonedDateTime

@Source
abstract class UnderDogsScans : KeiSource() {

    override suspend fun getPopularMangaList(page: Int) = getMangaList(page) { addQueryParameter("sort", "rating_desc") }

    override suspend fun getLatestMangaList(page: Int) = getMangaList(page) {}

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getMangaList(page) {
        if (query.isNotBlank()) addQueryParameter("q", query)
        filters.filterIsInstance<SelectFilter>().forEach { it.addTo(this) }
    }

    private suspend fun getMangaList(page: Int, parameters: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$baseUrl/search".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .apply(parameters)
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return MangasPage(
            document.parseMangas(".card-series", ".card-title"),
            document.selectFirst("a.search-page-btn[aria-label=Next page]") != null,
        )
    }

    // Novels are text
    private fun Document.parseMangas(cardSelector: String, titleSelector: String) = select("$cardSelector:not(:has(.type-badge--novel))").map { card ->
        SManga(
            url = card.absUrl("href").toHttpUrl().pathSegments[1],
            title = card.selectFirst(titleSelector)!!.text(),
            thumbnailUrl = card.selectFirst("img")?.coverUrl(),
        )
    }

    // The page asks for a smaller copy, "cover.avif?w=400"
    private fun Element.coverUrl() = absUrl("src").substringBefore('?')

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] !in listOf("series", "read")) return null
        val slug = url.pathSegments.getOrNull(1)?.ifEmpty { null } ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        // The site only says how long ago, so a chapter keeps the date it was first seen with
        val knownDates = chapters.associate { it.url to it.dateUpload }
        val now = ZonedDateTime.now()
        return SMangaUpdate(
            document.parseDetails(manga.url),
            document.select(".sch-row").map { it.parseChapter(manga.url, knownDates, now) },
        )
    }

    private fun Document.parseDetails(slug: String): SManga {
        val type = selectFirst(".shero-type")?.text()
        return SManga(
            url = slug,
            title = selectFirst(".shero-title")!!.text(),
            thumbnailUrl = selectFirst(".shero-cover img")?.coverUrl(),
            author = selectFirst(".shero-author > span")?.text()?.tidyNames(),
            // The page only names the author
            artist = selectFirst("script[type=application/ld+json]")?.data()?.parseAs<LinkedDataDto>()?.artist?.tidyNames(),
            status = when (selectFirst(".shero-status")?.text()) {
                "Ongoing" -> SManga.Status.ONGOING
                "Completed" -> SManga.Status.COMPLETED
                "Hiatus" -> SManga.Status.ON_HIATUS
                "Dropped" -> SManga.Status.DROPPED
                else -> SManga.Status.UNKNOWN
            },
            description = MarkdownDescription.Builder().description(selectFirst("#synopsis"), keepNewlines = true).build(),
            genres = (listOfNotNull(type) + select(".shero-genre").map { it.text() }).distinct(),
            originalLanguage = comicTypeLanguage(type),
            stats = SManga.Stats(views = parseStat("Views"), likes = parseStat("Likes")),
            // The site's reader scrolls everything else
            readingMode = SManga.ReadingMode.LongStrip.takeIf { type != "Manga" },
        )
    }

    // "Wei Qi , Wen Xing"
    private fun String.tidyNames() = replace(" ,", ",")

    private fun Document.parseStat(label: String) = selectFirst(".shero-stat:has(.shero-stat-label:containsOwn($label)) .shero-stat-num")
        ?.text()?.parseCount()?.takeIf { it > 0 }

    private fun Element.parseChapter(slug: String, knownDates: Map<String, Long>, now: ZonedDateTime): SChapter {
        val number = absUrl("href").toHttpUrl().pathSegments[2]
        // "2mo ago · 10 pages · 38 views"
        val facts = selectFirst(".sch-meta")!!.text()
        return SChapter(
            url = number,
            name = selectFirst(".sch-title")!!.text(),
            number = number.toDouble(),
            dateUpload = knownDates[number] ?: parseDate(facts, now),
            thumbnail = selectFirst(".sch-timg")?.let { SChapter.Thumbnail(it.absUrl("src").replace("w=96", "w=200")) },
            stats = SChapter.Stats(views = VIEWS_REGEX.find(facts)?.value?.parseCount()),
            memo = buildJsonObject { put(SLUG, slug) },
        )
    }

    private fun parseDate(facts: String, now: ZonedDateTime): Long {
        val (count, unit) = AGO_REGEX.find(facts)?.destructured ?: return 0L
        val date = when (unit) {
            "m" -> now.minusMinutes(count.toLong())
            "h" -> now.minusHours(count.toLong())
            "d" -> now.minusDays(count.toLong())
            "w" -> now.minusWeeks(count.toLong())
            "mo" -> now.minusMonths(count.toLong())
            else -> now.minusYears(count.toLong())
        }
        return date.toInstant().toEpochMilli()
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/series/${manga.url}"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/read/${chapter.memo.getString(SLUG)}/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter) = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select(".reader-page > img")
        .mapIndexed { index, img -> Page(index, imageUrl = img.absUrl("data-src")) }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga) = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .parseMangas(".rel-card", ".rel-title")

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/search", Fetch.DOCUMENT).asJsoup()
        .select(".genre-dd-item[href^=/genre/]:not([href$=/novel])")
        .map { GenreDto(it.text(), it.absUrl("href").toHttpUrl().pathSegments[1]) }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = getFilters(data?.parseAs())

    companion object {
        private const val SLUG = "slug"
        private val AGO_REGEX = Regex("""(\d+)(mo|[mhdwy]) ago""")
        private val VIEWS_REGEX = Regex("""\S+ views""")
    }
}
