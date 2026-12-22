package eu.kanade.tachiyomi.extension.th.mangasuper

import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import keiyoushi.annotation.Source
import java.time.format.DateTimeFormatter
import java.util.Locale

// The site blocks every request to admin-ajax.php
@Source
abstract class MangaSuper : MadaraNoAjax() {
    // Search results carry no post ID, and with post IDs only their first page would load
    override val supportsPostId = false

    override val sendViewCount = false

    // Comments and summary come after the status
    override val mangaDetailsSelectorStatus = "div.summary-heading:contains(Status) + div"

    override val chapterDateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)
}
