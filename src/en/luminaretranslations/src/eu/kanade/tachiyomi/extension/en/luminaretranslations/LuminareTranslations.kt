package eu.kanade.tachiyomi.extension.en.luminaretranslations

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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Source
abstract class LuminareTranslations : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(SortFilter.POPULAR)))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter()))

    // The explore page lists every series and filters them in the browser, so this does the same
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val search = query.trim().lowercase()
        val genres = filters.filterIsInstance<GenreFilter>().flatMap { it.selected }
        val tags = filters.firstInstanceOrNull<TagFilter>()?.selected.orEmpty()
        val matchAll = filters.firstInstanceOrNull<MatchFilter>()?.matchAll ?: true
        val status = filters.firstInstanceOrNull<StatusFilter>()?.selected
        val author = filters.firstInstanceOrNull<AuthorFilter>()?.selected
        val artist = filters.firstInstanceOrNull<ArtistFilter>()?.selected
        val sort = filters.firstInstanceOrNull<SortFilter>() ?: SortFilter()

        fun List<String>.matches(values: List<String>) = isEmpty() || if (matchAll) values.containsAll(this) else any { it in values }

        val mangas = client.get("$baseUrl/series/", Fetch.DOCUMENT).asJsoup().seriesCards()
            .filter { card ->
                search in card.search &&
                    genres.matches(card.genres) &&
                    tags.matches(card.tags) &&
                    (status == null || card.status == status) &&
                    (author == null || author in card.authors) &&
                    (artist == null || artist in card.artists)
            }
            .sortedWith(sort.comparator)
            .let { if (sort.state?.ascending == true) it.reversed() else it }
            .map(SeriesCard::toSManga)
        return MangasPage(mangas, false)
    }

    // Novels share the page and are left out
    private fun Document.seriesCards() = select("a.s-card[data-type=manga]").map(::SeriesCard)

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "series") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        val document = client.get("$baseUrl/series/$slug/", Fetch.DOCUMENT).asJsoup()
        if (document.facts()["Type"] != "Manga") return null
        return parseDetails(slug, document).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseDetails(manga.url, document)) { parseChapters(manga, document) }
    }

    private fun parseDetails(slug: String, document: Document): SManga {
        val info = document.selectFirst(".series-info")!!
        val facts = document.facts()
        return SManga(
            url = slug,
            title = info.selectFirst("h1")!!.text(),
            thumbnailUrl = document.selectFirst(".series-cover img")?.largestImageUrl(),
            author = facts["Author"],
            artist = facts["Illustrator"],
            genres = listOfNotNull(facts["Type"]) + info.select(".tag-row a").map { it.text() },
            status = when (facts["Status"]) {
                "Ongoing", "Translating" -> SManga.Status.ONGOING
                "Completed" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            description = MarkdownDescription.Builder()
                .description(info.selectFirst("#synopsis .text"))
                .build(),
            altTitles = info.select(".aka div span").map { it.text() },
            rating = SManga.Rating.of(info.selectFirst("#rate-avg")?.text()?.toDoubleOrNull(), max = 5, votes = info.selectFirst("#rate-count")?.text()?.trim('(', ')')?.toIntOrNull()),
        )
    }

    // "About this series" panel, "—" for an empty value
    private fun Document.facts(): Map<String, String> = select(".series-side dl.facts > div")
        .associate { it.selectFirst("dt")!!.text() to it.selectFirst("dd")!!.text() }
        .filterValues { it != "—" }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select(".series-side .mini-grid a")
        .map { link ->
            SManga(
                url = link.absUrl("href").toHttpUrl().pathSegments[1],
                title = link.selectFirst(".clamp-2")!!.text(),
                thumbnailUrl = link.selectFirst("img")?.largestImageUrl(),
            )
        }

    // The page lists volume blocks and the newer, unassigned chapters in no single order
    @Suppress("KeiChapterSort")
    private suspend fun parseChapters(manga: SManga, document: Document): List<SChapter> {
        val rows = document.select("#vols li[data-id]")
        val dates = rows.map { it.attr("data-id") }.chunked(100).flatMap { ids ->
            val url = "$baseUrl/wp-json/wp/v2/chapter".toHttpUrl().newBuilder()
                .addQueryParameter("include", ids.joinToString(","))
                .addQueryParameter("per_page", "100")
                .addQueryParameter("_fields", "id,date_gmt")
                .build()
            client.get(url, Fetch.XHR).parseAs<List<ChapterDateDto>>()
        }.associate { it.id.toString() to DateTimeFormatter.ISO_LOCAL_DATE_TIME.tryParseDateTime(it.dateGmt, ZoneOffset.UTC) }

        return rows.map { row ->
            val id = row.attr("data-id")
            // #vol-all holds the chapters without a volume
            val volume = row.parent()!!.takeIf { it.id() != "vol-all" }
                ?.closest(".volume")?.selectFirst(".vol-head .name")?.ownText()
            SChapter(
                url = id,
                name = listOfNotNull(volume, row.selectFirst(".ttl")!!.text()).joinToString(" - "),
                // The row's search text ends with the chapter number: "ch. 3.1 chapter 3.1 3.1"
                number = row.attr("data-text").substringAfterLast(' ').toDoubleOrNull() ?: Double.NaN,
                dateUpload = dates[id] ?: 0L,
                memo = buildJsonObject { put("seriesSlug", manga.url) },
            )
        }.sortedByDescending { it.number?.takeUnless { n -> n.isNaN() } ?: Double.NEGATIVE_INFINITY }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/series/${manga.url}/"

    // Post-id url, the site redirects it to the chapter's slug path
    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/series/${chapter.memo["seriesSlug"]!!.string}/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("#r-content img[data-src]")
        .mapIndexed { i, img -> Page(i, imageUrl = img.absUrl("data-src")) }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/series/", Fetch.DOCUMENT).asJsoup()
        val cards = document.seriesCards()

        // The sidebar also counts novels: keep the options some manga has
        fun Iterable<FilterOption>.used(values: (SeriesCard) -> Collection<String>): List<FilterOption> {
            val used = cards.flatMapTo(HashSet(), values)
            return filter { it.slug in used }
        }
        fun options(select: String) = document.select(".filters select#$select option[value~=.]")
            .map { FilterOption(it.text().replace(COUNT_SUFFIX, ""), it.attr("value")) }

        val genreChips = document.select(".filters [data-chips=genre]")
        return FilterData(
            genres = genreChips.first()!!.select("button[data-genre]").map { FilterOption(it.ownText(), it.attr("data-genre")) }.used { it.genres },
            demographics = genreChips.drop(1).flatMap { it.select("button[data-genre]") }.map { FilterOption(it.ownText(), it.attr("data-genre")) }.used { it.genres },
            tags = document.select(".filters [data-chips=tag] button[data-tag]").map { FilterOption(it.attr("data-label"), it.attr("data-tag")) }.used { it.tags },
            statuses = document.select(".filters button[data-status]").map { FilterOption(it.attr("data-label"), it.attr("data-status")) }.used { listOf(it.status) },
            authors = options("f-author").used { it.authors },
            artists = options("f-artist").used { it.artists },
        ).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filterData = data?.parseAs<FilterData>() ?: return FilterList(SortFilter(SortFilter.POPULAR), MatchFilter())
        return FilterList(
            listOfNotNull(
                SortFilter(SortFilter.POPULAR),
                GenreFilter("Genres", filterData.genres),
                filterData.demographics.takeIf { it.isNotEmpty() }?.let { GenreFilter("Demographic", it) },
                TagFilter(filterData.tags),
                MatchFilter(),
                StatusFilter(filterData.statuses),
                AuthorFilter(filterData.authors),
                ArtistFilter(filterData.artists),
            ),
        )
    }

    companion object {
        private val COUNT_SUFFIX = """\s*\(\d+\)$""".toRegex()
    }
}
