package eu.kanade.tachiyomi.extension.es.topcomicporno

import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import keiyoushi.annotation.Source
import keiyoushi.source.model.SManga
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class TopComicPorno : MadaraNoAjax() {
    override val chapterDateFormat = DateTimeFormatter.ofPattern("MMM dd, yy", Locale("es"))
    override val chapterMode = ChapterMode.MangaAjax
    override val supportsPostId = false

    override fun archiveTitle(element: Element, link: Element): String = link.selectFirst("h3")?.text()?.takeIf(String::isNotBlank) ?: link.text()

    override fun nextPageSelector() = "a.next.page-numbers"

    override val mangaDetailsSelectorTitle = "header.mq-series-heading h1"
    override val mangaDetailsSelectorThumbnail = "a.mq-series-cover img"
    override val mangaDetailsSelectorDescription = "#mq-synopsis"
    override val mangaDetailsSelectorStatus = "span.mq-series-status"
    override val pageListParseSelector = "img.wp-manga-chapter-img"
    override fun searchCardSelector() = "article.mq-card"
    override fun archiveSelector() = super.archiveSelector() + ", article.mq-card"
    override val archiveUrlSelector = ".post-title a, a.mq-card-story"

    override val ongoingStatus = super.ongoingStatus + arrayOf("en publicación", "en publicacion")
    override val hiatusStatus = super.hiatusStatus + arrayOf("en pausa")

    override fun parseDetails(document: Document, id: String, preserveUrl: String?): SManga {
        val manga = super.parseDetails(document, id, preserveUrl)
        val genres = document.selectFirst("header.mq-series-heading p.mq-eyebrow")
            ?.text()
            .orEmpty()
            .split(",")
            .map(String::trim)
            .filter(String::isNotEmpty)
        manga.genres = (manga.genres + genres).distinctBy(String::lowercase)
        return manga
    }

    override fun descriptionParagraphs(document: Document): List<String> = super.descriptionParagraphs(document)
        .filterNot { paragraph -> AD_MARKERS.any { paragraph.contains(it, ignoreCase = true) } }

    private companion object {
        val AD_MARKERS = listOf("TopComicPorno", "manhwas.es", "Telegram")
    }
}
