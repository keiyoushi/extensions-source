package eu.kanade.tachiyomi.extension.en.readtokyoghoulretokyoghoulmangaonline

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source

@Source
abstract class ReadTokyoGhoulReTokyoGhoulMangaOnline : MangaCatalog() {
    override val sourceList = listOf(
        Pair("Tokyo Ghoul", "tokyo-ghoul"),
        Pair("Tokyo Ghoul Jack", "tokyo-ghoul-jack"),
        Pair("Gorilla", "this-gorilla-will-die-in-1-day"),
        Pair("Zakki", "tokyo-ghoul-zakki"),
        Pair("Light Novel", "tokyo-ghoul-re-light-novels"),
        Pair("Choujin X", "choujin-x"),
        Pair("Tokyo Ghoul re", "tokyo-ghoulre"),
    )
}
