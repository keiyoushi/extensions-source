package eu.kanade.tachiyomi.extension.en.manhuausunoriginal

import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import keiyoushi.annotation.Source
import org.jsoup.nodes.Element

@Source
abstract class ManhuaUSUnoriginal : MadaraNoAjax() {
    override val supportsPostId = false
    override val chapterMode = ChapterMode.MangaAjax

    override fun archiveSelector() = "a.acard, .c-tabs-item__content"
    override val archiveUrlSelector = "a.acard, .post-title a"
    override fun archiveTitle(element: Element, link: Element) = element.selectFirst(".ac-t")?.text() ?: link.text()
    override val filterGenresSelector = "#gchips"

    override val mangaDetailsSelectorTitle = "h1.htitle"
    override val mangaDetailsSelectorThumbnail = ".hposter img"
    override val mangaDetailsSelectorStatus = ".l:matchesOwn(^Status$) + .v"
    override val mangaDetailsSelectorDescription = "#syn"
    override val mangaDetailsSelectorGenre = ".hchips a.chip"
    override val altNameSelector = ".l:matchesOwn(^Alternative$) + .v"
}
