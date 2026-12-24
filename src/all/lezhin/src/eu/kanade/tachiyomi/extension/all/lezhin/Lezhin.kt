package eu.kanade.tachiyomi.extension.all.lezhin

import eu.kanade.tachiyomi.multisrc.balcony.Balcony
import keiyoushi.annotation.Source

@Source
abstract class Lezhin : Balcony() {

    override val balconyId
        get() = when (lang) {
            "es" -> "LEZHIN_ES"
            "fr" -> "LEZHINFR_COM"
            "de" -> "LEZHINDE_COM"
            else -> "LEZHINTH_COM"
        }
}
