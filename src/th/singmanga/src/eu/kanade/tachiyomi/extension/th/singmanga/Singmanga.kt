package eu.kanade.tachiyomi.extension.th.singmanga

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import keiyoushi.annotation.Source
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import org.jsoup.nodes.Document

@Source
abstract class Singmanga : MangaThemesia() {
    override fun chapterListParse(document: Document): List<SChapter> = super.chapterListParse(document).reversed()

    // Old chapters link their images to the former domain of Flash-Manga, the sister site, now parked
    override fun pageListParse(document: Document): List<Page> = super.pageListParse(document).map { page ->
        Page(page.index, imageUrl = page.imageUrl!!.replace("flash-manga.com/", "flash-manga.net/"))
    }
}
