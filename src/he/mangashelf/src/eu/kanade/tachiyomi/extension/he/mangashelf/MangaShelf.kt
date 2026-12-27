package eu.kanade.tachiyomi.extension.he.mangashelf

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class MangaShelf : Madara() {

    override val chapterMode = ChapterMode.MangaAjax

    override val chapterDateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)

    override val altNameSelector = ".summary-heading:contains(שמות נוספים) + .summary-content"

    override val ongoingStatus = arrayOf("פעיל")

    // The second one is the site's label for one-shots
    override val completedStatus = arrayOf("הושלם", "חד פעמי")

    override val cancelledStatus = arrayOf("הופסק")

    override fun processThumbnail(url: String?, fromSearch: Boolean) = url?.withoutWordPressSize()
}
