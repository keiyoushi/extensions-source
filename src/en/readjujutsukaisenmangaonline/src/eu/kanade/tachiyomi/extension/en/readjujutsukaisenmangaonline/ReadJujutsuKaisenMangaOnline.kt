package eu.kanade.tachiyomi.extension.en.readjujutsukaisenmangaonline

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source

@Source
abstract class ReadJujutsuKaisenMangaOnline : MangaCatalog() {
    override val sourceList = listOf(
        Pair("Jujutsu Kaisen", "jujutsu-kaisen"),
        Pair("Jujutsu Kaisen 0", "jujutsu-kaisen-0"),
        Pair("JJK Colored", "jujutsu-kaisen-colored"),
        Pair("Fan Scan", "jujutsu-kaisen-fan-scan"),
        Pair("JJK Light Novel", "jujutsu-kaisen-first-light-novel"),
        Pair("2nd Light Novel", "jujutsu-kaisen-second-light-novel"),
        Pair("No.9", "no-9"),
        Pair("Fanbook", "jujutsu-kaisen-official-fanbook"),
    )
}
