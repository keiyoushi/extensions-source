package eu.kanade.tachiyomi.extension.tr.turkcemanga

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class TurkceManga : Madara() {

    override val chapterMode = ChapterMode.MangaAjax

    override val chapterDateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("tr"))

    override val ongoingStatus = arrayOf("Devam Etmekte")

    override val seriesTypeSelector = ".summary-heading:contains(Tip) + .summary-content"

    override fun processThumbnail(url: String?, fromSearch: Boolean) = url?.withoutWordPressSize()
}
