package eu.kanade.tachiyomi.extension.ja.jmangaat

import eu.kanade.tachiyomi.multisrc.zing.Zing
import keiyoushi.annotation.Source

@Source
abstract class JmangaAt : Zing() {
    override val mangaSubString = "manga-raw"

    // Series without a synopsis have a line of search keywords instead
    override val descriptionSelector = ".z-single-mg .content-text:not(:contains(torrent))"

    override val supportsRelatedMangas = false
}
