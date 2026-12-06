package eu.kanade.tachiyomi.extension.th.flashmanga

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import keiyoushi.annotation.Source
import keiyoushi.source.model.SChapter
import org.jsoup.nodes.Document

@Source
abstract class FlashManga : MangaThemesia() {
    override fun chapterListParse(document: Document): List<SChapter> = super.chapterListParse(document).reversed()
}
