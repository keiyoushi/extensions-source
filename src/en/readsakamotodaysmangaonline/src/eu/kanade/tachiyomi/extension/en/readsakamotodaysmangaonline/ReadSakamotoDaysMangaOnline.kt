package eu.kanade.tachiyomi.extension.en.readsakamotodaysmangaonline

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source

@Source
abstract class ReadSakamotoDaysMangaOnline : MangaCatalog() {
    override val sourceList = listOf(
        "Sakamoto Days" to "sakamoto-days",
        "Sakamoto Days Digital Colored Comics" to "sakamoto-days-digital-colored-comics",
        "Sakamoto Days: Assassin's Method" to "sakamoto-days-assassins-method",
        "Sakamoto Days Official Fan Book" to "sakamoto-days-official-fan-book",
        "Sakamoto Holidays" to "sakamoto-holidays",
        "Garaku" to "garaku",
        "Locker Room" to "locker-room",
    )
}
