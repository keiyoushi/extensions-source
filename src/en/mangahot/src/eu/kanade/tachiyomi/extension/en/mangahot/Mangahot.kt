package eu.kanade.tachiyomi.extension.en.mangahot

import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class Mangahot : Madara() {

    override val genreDirectory = "genre"
    override val chapterMode = ChapterMode.AdminAjaxGetChapters
    override val chapterDateFormat = DateTimeFormatter.ofPattern("d MMM yy", Locale.ENGLISH)

    override val seriesTypeSelector = ".post-content_item:has(h5:matchesOwn(^\\s*Type\\s*$)) .summary-content"

    override val altTitlesHeading = "Associated Name(s)"

    override val statusFilterOptions = listOf(
        intl["status_filter_ongoing"] to "on-going",
        intl["status_filter_completed"] to "end",
        intl["status_filter_canceled"] to "canceled",
        intl["status_filter_on_hold"] to "on-hold",
        intl["status_filter_upcoming"] to "upcoming",
    )

    override fun parseArchive(document: Document): List<SManga> = document.select(archiveSelector()).mapNotNull { element ->
        val id = element.attr("data-post-id").ifBlank { element.postId().orEmpty() }
        archiveManga(element, id)
    }

    // Live genre labels include counts like "Action (159)"; strip them.
    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<GenreDto>>()?.map { GenreDto(it.name.replace(COUNTS_SUFFIX, ""), it.slug) }.orEmpty()
        return FilterList(
            UriPartFilter(intl["order_by_filter_title"], "m_orderby", orderByFilterOptions),
            StatusFilter(intl["status_filter_title"], statusFilterOptions),
            Filter.Separator(),
            GenreList(intl["genre_filter_title"], genres),
            MatchAllGenresFilter(),
            UriPartFilter("Content Rating", "adult", CONTENT_RATING_OPTIONS),
            Filter.Separator(),
            TextFilter(intl["author_filter_title"], "author"),
            TextFilter(intl["artist_filter_title"], "artist"),
            TextFilter(intl["year_filter_title"], "release"),
        )
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genresSelected = filters.firstInstanceOrNull<GenreList>()?.state?.any { it.state } == true
        val builder = baseUrl.toHttpUrl().newBuilder()
            .encodedPath(if (page > 1) "/page/$page/" else "/")
            .addQueryParameter("s", query)
            .addQueryParameter("post_type", "wp-manga")
        filters.forEach { filter ->
            when (filter) {
                is TextFilter -> if (filter.state.isNotBlank()) builder.addQueryParameter(filter.param, filter.state)
                is StatusFilter -> filter.state.filter { it.state }.forEach { builder.addQueryParameter("status[]", it.slug) }
                is MatchAllGenresFilter -> if (filter.state && genresSelected) builder.addQueryParameter("op", "1")
                is UriPartFilter -> filter.key().takeIf(String::isNotEmpty)?.let { builder.addQueryParameter(filter.param, it) }
                is GenreList -> filter.state.filter { it.state }.forEach { builder.addQueryParameter("genre[]", it.slug) }
                else -> Unit
            }
        }
        val document = client.get(builder.build(), Fetch.DOCUMENT).asJsoup()
        return MangasPage(parseArchive(document), document.selectFirst("a.nextpostslink") != null)
    }

    override fun parseDetails(document: Document, id: String, preserveUrl: String?): SManga = super.parseDetails(document, id, preserveUrl).apply {
        description = MarkdownDescription.Builder()
            .description(document.selectFirst(mangaDetailsSelectorDescription))
            .info(document.summaryRow("Type")?.textOrNull())
            .build()
        val votes = document.selectFirst("#countrate")?.text()?.toIntOrNull()
        rating = SManga.Rating.of(document.selectFirst("#averagerate")?.text()?.toDoubleOrNull(), max = 5, votes = votes)
            .takeIf { votes != 0 }
        // Alts are separated by ", "; names may contain their own commas, so splitting is approximate.
        altTitles = document.summaryRow("Alternative")?.ownText()?.takeIf { it.isNotEmpty() && !isUpdating(it) }?.split(", ").orEmpty()
        extraInfo = listOf(SManga.ExtraInfo("Release", document.summaryRow("Release")?.textOrNull()))
    }

    override fun processThumbnail(url: String?, fromSearch: Boolean): String? = url?.withoutWordPressSize()

    private fun Document.summaryRow(label: String): Element? = select(".post-content_item")
        .firstOrNull { it.selectFirst("h5")?.text() == label }
        ?.selectFirst(".summary-content")

    companion object {
        private val COUNTS_SUFFIX = Regex("""\s*\(\d+\)\s*$""")
        private val CONTENT_RATING_OPTIONS = listOf(
            "All (include 18+)" to "",
            "Exclude 18+" to "0",
            "Only 18+" to "1",
        )
    }
}
