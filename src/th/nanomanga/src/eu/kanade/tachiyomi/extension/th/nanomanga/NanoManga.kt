package eu.kanade.tachiyomi.extension.th.nanomanga

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import keiyoushi.source.model.SManga
import keiyoushi.utils.parseCount
import org.jsoup.nodes.Document
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class NanoManga : Madara() {
    override val chapterDateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)

    override fun processThumbnail(url: String?, fromSearch: Boolean) = url?.withoutWordPressSize()

    override fun parseDetails(document: Document, id: String, preserveUrl: String?) = super.parseDetails(document, id, preserveUrl).apply {
        // Rank and views in one text: "1st, it has 3.5M views"
        val views = document.selectFirst(".post-content_item:contains(Rank) .summary-content")?.text()
        stats = SManga.Stats(views = views?.substringAfter("it has")?.parseCount())
        extraInfo = listOf(SManga.ExtraInfo("ปีที่เผยแพร่", document.selectFirst(".post-content_item a[href*=/manga-release/]")?.text()))
    }
}
