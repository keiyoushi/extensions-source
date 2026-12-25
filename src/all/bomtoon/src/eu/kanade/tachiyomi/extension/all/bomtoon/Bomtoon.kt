package eu.kanade.tachiyomi.extension.all.bomtoon

import eu.kanade.tachiyomi.multisrc.balcony.Balcony
import keiyoushi.annotation.Source

@Source
abstract class Bomtoon : Balcony() {

    override val balconyId get() = if (lang == "ko") "BOMTOON_COM" else "BOMTOON_TW"

    override val hasManga get() = lang == "ko"
}
