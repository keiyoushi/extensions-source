package eu.kanade.tachiyomi.extension.en.nyanukafe

import eu.kanade.tachiyomi.multisrc.keyoapp.Keyoapp
import keiyoushi.annotation.Source

@Source
abstract class NyanuKafe : Keyoapp() {
    override fun popularMangaSelector(): String = ".series-splide .splide__slide:not(.splide__slide--clone)"
}
