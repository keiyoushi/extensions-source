package eu.kanade.tachiyomi.extension.ja.beltoon

import eu.kanade.tachiyomi.multisrc.balcony.Balcony
import keiyoushi.annotation.Source
import keiyoushi.utils.decodeHex

@Source
abstract class Beltoon : Balcony() {

    override val balconyId get() = "BELTOON_JP"

    // Most series have no other cover
    override val coverType get() = "VERTICAL"

    // The site gives the popular list for it
    override val hasNewSort get() = false

    // Nearly all titles are books sold as EPUB files, which can't be read here even once bought.
    // Their tab also has about a hundred readable series, which only the search finds
    override val hiddenTab get() = "schedule/comic?groupMenu=ANYTIME"

    override fun isHidden(alias: String) = alias.startsWith("M_")

    override val imageKey = "57e87c8a4d50b7c3456dbab4ab144b200826e62459039c9915d1e5f5e0bf3a51".decodeHex()
}
