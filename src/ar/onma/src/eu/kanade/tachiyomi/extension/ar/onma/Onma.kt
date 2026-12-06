package eu.kanade.tachiyomi.extension.ar.onma

import eu.kanade.tachiyomi.multisrc.mmrcms.MMRCMS
import keiyoushi.annotation.Source
import keiyoushi.source.model.SManga
import keiyoushi.utils.textOrNull
import org.jsoup.nodes.Document

@Source
abstract class Onma : MMRCMS() {

    override val detailsTitleSelector = ".panel-heading"

    override fun searchMangaSelector() = "div.chapter-container"

    override fun mangaDetailsParse(document: Document): SManga = super.mangaDetailsParse(document).apply {
        document.select(".panel-body h3").forEach { element ->
            when (element.ownText().lowercase().removeSuffix(" :")) {
                in detailAuthor -> author = element.selectFirst("div.text")?.textOrNull()

                in detailArtist -> artist = element.selectFirst("div.text")?.textOrNull()

                in detailGenre -> genre = element.select("div.text a").joinToString { it.text() }.ifEmpty { null }

                in detailStatus -> status = when (element.selectFirst("div.text")?.text()) {
                    in detailStatusComplete -> SManga.Status.COMPLETED
                    in detailStatusOngoing -> SManga.Status.ONGOING
                    in detailStatusDropped -> SManga.Status.CANCELLED
                    else -> SManga.Status.UNKNOWN
                }
            }
        }
    }
}
