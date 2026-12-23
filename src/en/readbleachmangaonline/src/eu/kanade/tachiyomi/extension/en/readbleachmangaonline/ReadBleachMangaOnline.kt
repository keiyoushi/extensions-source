package eu.kanade.tachiyomi.extension.en.readbleachmangaonline

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source

@Source
abstract class ReadBleachMangaOnline : MangaCatalog() {
    override val sourceList = listOf(
        "Bleach" to "bleach",
        "Bleach Digital Colored Comics" to "bleach-digital-colored-comics",
        "Bleach: The Unforgivens" to "bleach-the-unforgivens",
        "Bleach: Can't Fear Your Own World" to "bleach-cant-fear-your-own-world",
        "Bleach Unmasked Short Stories" to "bleach-unmasked-short-stories",
        "Bleach One Shot: Burn the Witch" to "bleach-one-shot-burn-the-witch",
        "Zombie Powder" to "zombie-powder",
    )
}
