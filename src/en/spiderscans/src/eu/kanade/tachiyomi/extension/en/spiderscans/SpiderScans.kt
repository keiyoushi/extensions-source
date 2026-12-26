package eu.kanade.tachiyomi.extension.en.spiderscans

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
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

@Source
abstract class SpiderScans : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(SortFilter.POPULAR)))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().addPathSegment("manga").apply {
            if (page > 1) addPathSegments("page/$page")
            addPathSegment("")
            if (query.isNotBlank()) addQueryParameter("search", query.trim())
            filters.filterIsInstance<SelectFilter>().forEach { it.addTo(this) }
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return MangasPage(
            mangas = document.select(".manga-card > a").map(::mangaFromElement),
            hasNextPage = document.selectFirst("a.btn-gold.btn-sm[href*=/manga/] + a") != null,
        )
    }

    private fun mangaFromElement(link: Element) = SManga(
        url = getUrlWithoutDomain(link.absUrl("href")),
        title = link.selectFirst(".manga-card-title")!!.text(),
        thumbnailUrl = link.selectFirst(".manga-card-img")?.absUrl("src"),
    )

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val seriesUrl = when (url.pathSegments[0]) {
            "manga" -> url
            "chapter" -> client.get(url, Fetch.DOCUMENT).asJsoup().selectFirst("a.reader-nav-btn[href*=/manga/]")?.absUrl("href")?.toHttpUrl()
            else -> null
        }
        val slug = seriesUrl?.encodedPathSegments?.getOrNull(1)?.takeUnless { it.isEmpty() || it == "page" } ?: return null
        return getMangaUpdate(SManga(url = "/manga/$slug/", title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = parseDetails(manga, document),
            chapters = document.selectFirst("script:containsData(SS_ALL_CHAPTERS)")!!.data()
                .substringAfter("SS_ALL_CHAPTERS = ")
                .substringBeforeLast(';')
                .parseAs<List<ChapterDto>>()
                .map { it.toSChapter(::parseDate) },
        )
    }

    private fun parseDetails(manga: SManga, document: Document): SManga {
        val facts = document.select(".detail-meta-item").associate { it.child(0).text() to it.child(1).text() }
        val stats = document.select(".detail-stat").associate { it.child(2).text() to it.child(1).text() }
        val type = facts["Type"]
        return SManga(
            url = manga.url,
            title = document.selectFirst("h1")!!.text(),
            altTitles = document.selectFirst(".detail-alt-title")?.wholeText()?.split("\n", " • ").orEmpty(),
            thumbnailUrl = document.selectFirst(".detail-cover")?.absUrl("src"),
            author = facts["Author"],
            status = parseStatus(facts["Status"]),
            originalLanguage = comicTypeLanguage(type),
            contentRating = parseContentRating(facts["Age Rating"]),
            rating = SManga.Rating.of(stats["/ 5.0"]?.toDoubleOrNull(), max = 5, votes = stats["Ratings"]?.toIntOrNull()),
            description = MarkdownDescription.Builder().description(document.selectFirst(".detail-synopsis")).build(),
            genres = listOfNotNull(type) + document.select(".detail-tag").eachText(),
            extraInfo = listOf(SManga.ExtraInfo("Released", facts["Released"])),
            stats = SManga.Stats(views = stats["Views"]?.parseCount(), followers = stats["Bookmarks"]?.parseCount()),
        )
    }

    private fun parseStatus(status: String?) = when (status?.substringAfter(' ')) {
        "Ongoing" -> SManga.Status.ONGOING
        "Completed" -> SManga.Status.COMPLETED
        "Hiatus" -> SManga.Status.ON_HIATUS
        else -> SManga.Status.UNKNOWN
    }

    private fun parseContentRating(rating: String?) = when (rating?.substringBefore(' ')) {
        "All" -> SManga.ContentRating.Everyone
        "Teen" -> SManga.ContentRating.Teen
        "Mature" -> SManga.ContentRating.Mature
        else -> null
    }

    // "6 hours ago", "3 weeks ago", then "Nov 24, 2026" from a month on
    private fun parseDate(date: String): Long {
        if (!date.endsWith(" ago")) return DATE_FORMAT.tryParseDate(date, ZoneOffset.UTC)
        val (count, unit) = date.split(' ')
        val age = count.toLongOrNull() ?: return 0
        val now = ZonedDateTime.now(ZoneOffset.UTC)
        return when (unit.removeSuffix("s")) {
            "min", "minute" -> now.minusMinutes(age)
            "hour" -> now.minusHours(age)
            "day" -> now.truncatedTo(ChronoUnit.DAYS).minusDays(age)
            "week" -> now.truncatedTo(ChronoUnit.DAYS).minusWeeks(age)
            else -> return 0
        }.toInstant().toEpochMilli()
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select("#tab-related a.manga-card")
        .map(::mangaFromElement)

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select(".reader-page-img")
        .mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("src")) }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/manga/", Fetch.DOCUMENT).asJsoup()
        .select(".genre-filter-chip[data-genre]")
        .associate { it.text() to it.attr("data-genre") }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull(
            SortFilter(),
            StatusFilter(),
            TypeFilter(),
            data?.parseAs<Map<String, String>>()?.let(::GenreFilter),
        ),
    )

    companion object {
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)
    }
}
