package eu.kanade.tachiyomi.extension.tr.noxsubs

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import keiyoushi.annotation.Source
import org.jsoup.nodes.Document

@Source
abstract class NoxSubs : MangaThemesia() {

    override val datePattern = "dd.MM.yyyy"

    override val seriesTypeSelector = ".infotable tr:contains(Tür) td:last-child"

    // The site lists chapters from the first to the last
    override fun chapterListParse(document: Document) = super.chapterListParse(document).asReversed()
}
