package eu.kanade.tachiyomi.extension.all.grabberzone

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import keiyoushi.source.model.SChapter
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class GrabberZone : Madara() {
    override val chapterDateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ENGLISH)
    override val mangaSubString = "comics"

    override fun chapterFromElement(element: Element, mangaPath: String): SChapter? = super.chapterFromElement(element, mangaPath)?.apply {
        name = element.selectFirst("a + a")!!.text()
    }
}
