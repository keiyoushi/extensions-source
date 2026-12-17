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

    // Recent chapters have a Thai relative date such as "9 นาที ago"
    override fun parseChapterDate(date: String?): Long = super.parseChapterDate(
        date?.let { THAI_UNITS.entries.fold(it) { value, (thai, english) -> value.replace(thai, english) } },
    )

    companion object {
        // "วินาที" (second) contains "นาที" (minute), so it goes first
        private val THAI_UNITS = linkedMapOf(
            "วินาที" to "second",
            "นาที" to "minute",
            "ชั่วโมง" to "hour",
            "วัน" to "day",
            "สัปดาห์" to "week",
            "เดือน" to "month",
            "ปี" to "year",
        )
    }
}
