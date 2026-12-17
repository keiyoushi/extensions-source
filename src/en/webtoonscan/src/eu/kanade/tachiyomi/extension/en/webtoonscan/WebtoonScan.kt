package eu.kanade.tachiyomi.extension.en.webtoonscan

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.ownTextOrNull
import keiyoushi.utils.textOrNull
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class WebtoonScan : Madara() {

    override val mangaSubString = "manhwa"
    override val genreDirectory = "genre"
    override val chapterMode = ChapterMode.AdminAjaxGetChapters
    override val seriesTypeSelector = ".post-content_item:has(h5:matchesOwn(^\\s*Type\\s*$)) .summary-content"

    override val chapterDateFormat = DateTimeFormatter.ofPattern("d MMM yy", Locale.ENGLISH)

    override val altTitlesHeading = "Alternative Name(s)"

    override fun parseDetails(
        document: Document,
        id: String,
        preserveUrl: String?,
    ): SManga = super.parseDetails(document, id, preserveUrl).apply {
        val type = document.summaryRow("Type")?.textOrNull()
        genres = genres.filterNot { it == type }

        description = MarkdownDescription.Builder()
            .description(document.selectFirst(mangaDetailsSelectorDescription))
            .info(type)
            .build()
        val votes = document.selectFirst("#countrate")?.text()?.toIntOrNull()
        rating = SManga.Rating.of(document.selectFirst("#averagerate")?.text()?.toDoubleOrNull(), max = 5, votes = votes)
            .takeIf { votes != 0 }
        altTitles = document.summaryRow("Alternative")?.ownTextOrNull()
            ?.takeUnless(::isUpdating)
            ?.split(", ")
            .orEmpty()
        extraInfo = listOf(SManga.ExtraInfo("Release", document.summaryRow("Release")?.textOrNull()))
    }

    private fun Document.summaryRow(label: String): Element? = select(".post-content_item")
        .firstOrNull { it.selectFirst("h5")?.text() == label }
        ?.selectFirst(".summary-content")
}
