package eu.kanade.tachiyomi.extension.en.readsololevelingmangamanhwaonline

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source

@Source
abstract class ReadSoloLevelingMangaManhwaOnline : MangaCatalog() {
    override val sourceList = listOf(
        Pair("Solo Leveling Manhwa", "solo-leveling"),
        Pair("Solo Leveling Light Novel", "solo-leveling-light-novel"),
        // Pair("Audio book", "solo-leveling-audiobook"), // Audio
        Pair("Solo Leveling : Ragnarok", "solo-leveling-ragnarok"),
        Pair("SL: Ragnarok Novel", "solo-leveling-ragnarok-novel"),
    )
}
