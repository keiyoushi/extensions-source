package eu.kanade.tachiyomi.extension.en.arenascans

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import keiyoushi.annotation.Source
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseCount
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document

@Source
abstract class ArenaScans : MangaThemesia() {
    override val datePattern = "MMM d, yyyy"

    // Browse and search results, then the related series of a series page
    override fun searchMangaSelector() = ".mrc-title, .mrc-panel--related .mrc-card"

    // The home page has a .postbody with a title too
    override val seriesDetailsSelector = ".mrc-series"
    override val seriesArtistSelector = ".tsinfo .imptdt:contains(Artist) i"
    override val seriesAuthorSelector = ".tsinfo .imptdt:contains(Author) i"
    override val seriesGenreSelector = ".mgen a"

    override fun mangaDetailsParse(document: Document) = super.mangaDetailsParse(document).apply {
        // Newer series have the type only in the link
        val type = document.selectFirst(".tsinfo a[href*='type=']")?.absUrl("href")?.toHttpUrl()?.queryParameter("type")
        genres = (genres + listOfNotNull(type?.replaceFirstChar(Char::uppercase))).distinct()
        originalLanguage = comicTypeLanguage(type)
        altTitles = altTitles.mapNotNull { it.removeEmptyPlaceholder() }
        description = MarkdownDescription.Builder()
            .description(document.selectFirst(seriesDescriptionSelector))
            .build()
        stats = SManga.Stats(followers = document.selectFirst(".mrc-fact--saved dd")?.text()?.parseCount())
        extraInfo = listOf(SManga.ExtraInfo("Serialization", document.selectFirst(".tsinfo .imptdt:contains(Serialization) i")?.text()))
    }

    override val statusOptions = arrayOf(
        intl["status_filter_option_all"] to "",
        intl["status_filter_option_ongoing"] to "ongoing",
        intl["status_filter_option_completed"] to "completed",
        intl["status_filter_option_hiatus"] to "hiatus",
    )

    override fun parseGenres(document: Document) = document.select("label:has(input[name=genre[]])").map { label ->
        GenreData(label.text(), label.selectFirst("input")!!.attr("value"))
    }
}
