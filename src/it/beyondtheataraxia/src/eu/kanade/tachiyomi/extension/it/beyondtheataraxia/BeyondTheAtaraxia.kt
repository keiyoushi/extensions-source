package eu.kanade.tachiyomi.extension.it.beyondtheataraxia

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import keiyoushi.source.model.SChapter
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class BeyondTheAtaraxia : Madara() {

    override val chapterMode = ChapterMode.MangaAjax

    override val chapterDateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ITALIAN)

    override fun processThumbnail(url: String?, fromSearch: Boolean) = url?.withoutWordPressSize()

    override fun chapterFromElement(element: Element, mangaPath: String): SChapter? = super.chapterFromElement(element, mangaPath)?.apply {
        volume = VOLUME_REGEX.find(element.selectFirst("a")!!.attr("href"))?.groupValues?.get(1)?.toInt()
    }

    // The theme only knows the plurals
    override fun parseChapterDate(date: String?) = super.parseChapterDate(date?.replace("1 ora", "1 ore")?.replace("1 giorno", "1 giorni"))

    companion object {
        private val VOLUME_REGEX = Regex("""/volume-(\d+)/""")
    }
}
