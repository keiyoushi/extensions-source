package eu.kanade.tachiyomi.extension.en.hentaixyuri

import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import keiyoushi.annotation.Source
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class HentaiXYuri : MadaraNoAjax() {
    override val chapterDateFormat = DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.US)
    override val chapterMode = ChapterMode.MangaAjax

    // The view counter posts to admin-ajax.php, which answers 403 to visitors.
    override val sendViewCount = false
}
