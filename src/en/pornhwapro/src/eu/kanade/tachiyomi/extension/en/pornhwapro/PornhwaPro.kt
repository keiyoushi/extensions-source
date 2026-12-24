package eu.kanade.tachiyomi.extension.en.pornhwapro

import eu.kanade.tachiyomi.multisrc.qwikkomik.QwikKomik
import keiyoushi.annotation.Source

@Source
abstract class PornhwaPro : QwikKomik() {

    override val listRoute = "manhwa-list"

    override val types = listOf("Manga", "Manhwa", "Doujinshi", "Artist CG")

    override val imageProxy = "https://cdn.manhwature.com"

    // Every type has the same address
    override fun typeRoute(type: String) = "manhwa"
}
