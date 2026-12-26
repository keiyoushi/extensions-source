package eu.kanade.tachiyomi.extension.en.nyraxmanga

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import keiyoushi.annotation.Source
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class NyraxManga : MangaThemesia() {

    override fun chapterFromElement(element: Element) = super.chapterFromElement(element).apply {
        // PLUS membership chapters (li.chapter-is-locked) serve no pages to non-members.
        if (element.hasClass("chapter-is-locked")) {
            contentAccess = SChapter.ContentAccess.Locked
        }
    }

    override fun mangaDetailsParse(document: Document) = super.mangaDetailsParse(document).apply {
        if (document.selectFirst(".thumb .colored") != null) {
            genres = genres + "Color"
        }
        rating = SManga.Rating.of(
            document.selectFirst("[itemprop=ratingValue]")?.ownText()?.toFloatOrNull(),
            max = 10,
        )
    }
}
