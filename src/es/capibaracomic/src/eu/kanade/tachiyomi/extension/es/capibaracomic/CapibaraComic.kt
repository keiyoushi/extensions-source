package eu.kanade.tachiyomi.extension.es.capibaracomic

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.parseCount
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class CapibaraComic : Madara() {
    override val chapterMode = ChapterMode.MangaAjax
    override val chapterDateFormat = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", Locale.forLanguageTag("es"))

    override fun imageFromElement(element: Element) = element.attr("data-srcset").getSrcSetImage() ?: super.imageFromElement(element)

    // Original covers weigh up to 17 MB, too much for a list
    override fun processThumbnail(url: String?, fromSearch: Boolean) = if (fromSearch) url else url?.withoutWordPressSize()

    override fun parseDetails(document: Document, id: String, preserveUrl: String?) = super.parseDetails(document, id, preserveUrl).apply {
        contentRating = document.selectFirst(".manga-title-badges.adult")?.let { SManga.ContentRating.Adults }
        rating = SManga.Rating.of(
            value = document.selectFirst("#averagerate")?.text()?.toDoubleOrNull(),
            max = 5,
            votes = document.selectFirst("#countrate")?.text()?.toIntOrNull(),
        )
        // Rank and views in one text: "7th, tiene 1.2K visitas"
        val views = document.selectFirst(".post-content_item:contains(Rango) .summary-content")?.text()
        stats = SManga.Stats(views = views?.substringAfter("tiene")?.parseCount())
        extraInfo = listOf(SManga.ExtraInfo("Lanzamiento", document.selectFirst(".post-content_item a[href*=/manga-release/]")?.text()))
        // Paged series can carry the "Webtoon" tag next to their reading direction
        readingMode = when {
            "Lectura oriental" in genres -> SManga.ReadingMode.RightToLeft
            "Lectura occidental" in genres -> SManga.ReadingMode.LeftToRight
            "Webtoon" in genres -> SManga.ReadingMode.LongStrip
            else -> null
        }
    }

    override fun chapterFromElement(element: Element, mangaPath: String) = super.chapterFromElement(element, mangaPath)?.apply {
        volume = element.closest("li.parent")?.selectFirst("a.has-child")?.text()
            ?.let(VOLUME_REGEX::find)?.groupValues?.get(1)?.toInt()
        // The list shows the uploaded scans, up to several MB each; WordPress keeps a small copy of them
        thumbnail = element.selectFirst("img.thumb")?.let {
            SChapter.Thumbnail(it.absUrl("src").replace(UPLOAD_SUFFIX_REGEX, "-175x238$1"), 175.0 / 238)
        }
    }

    companion object {
        private val VOLUME_REGEX = Regex("""(?:tomo|vol[uú]men) (\d+)""", RegexOption.IGNORE_CASE)
        private val UPLOAD_SUFFIX_REGEX = Regex("""(?:-scaled)?(\.\w+)$""")
    }
}
