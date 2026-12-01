package eu.kanade.tachiyomi.extension.ko.manga24

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import keiyoushi.source.model.SChapter
import org.jsoup.nodes.Document
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class Manga24 : Madara() {

    override val chapterMode = ChapterMode.MangaAjax

    override val chapterDateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("M월 d, yyyy", Locale.KOREAN)

    // The site lists chapters oldest first
    override fun parseChapterList(document: Document, mangaPath: String): List<SChapter> = super.parseChapterList(document, mangaPath).reversed()

    override fun processThumbnail(url: String?, fromSearch: Boolean): String? = url?.withoutWordPressSize()
}
