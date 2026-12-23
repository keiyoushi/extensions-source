package eu.kanade.tachiyomi.extension.en.readkingdommangaonline

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source

@Source
abstract class ReadKingdomMangaOnline : MangaCatalog() {
    override val sourceList = listOf(
        Pair("Kingdom", "kingdom"),
        Pair("Li Mu", "li-mu"),
        Pair("Meng Wu & Chu Zi", "meng-wu-and-chu-zi-one-shot"),
        // Pair("History Spoilers", "kingdom-history-spoilers"), // PDF
    )
}
