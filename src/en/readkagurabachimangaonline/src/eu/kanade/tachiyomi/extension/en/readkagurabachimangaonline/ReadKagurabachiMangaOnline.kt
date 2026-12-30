package eu.kanade.tachiyomi.extension.en.readkagurabachimangaonline

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source

@Source
abstract class ReadKagurabachiMangaOnline : MangaCatalog() {
    override val sourceList = listOf(
        "Kagurabachi" to "kagurabachi",
        "Enten" to "enten",
        "Chain" to "chain",
        "Roku no Meiyaku" to "roks-death-testament",
        "Madogiwa de Amu" to "knitting-by-the-window",
        "Farewell! Cherry Boy!" to "farewell-cherry-boy",
    )
}
