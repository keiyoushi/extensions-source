package eu.kanade.tachiyomi.extension.ja.jmangaplus

import eu.kanade.tachiyomi.multisrc.zing.Zing
import keiyoushi.annotation.Source

@Source
abstract class Jmangaplus : Zing() {
    override val mangaSubString = "manga-raw"
}
