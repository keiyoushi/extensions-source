package eu.kanade.tachiyomi.extension.en.manhwahubto

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class ManhwaHubTo : Madara() {
    override val mangaSubString = "manhwa"
    override val genreDirectory = "genre"
    override val chapterMode = ChapterMode.AdminAjaxGetChapters
    override val chapterDateFormat = DateTimeFormatter.ofPattern("d MMM yy", Locale.ENGLISH)
}
