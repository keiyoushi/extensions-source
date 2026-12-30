package eu.kanade.tachiyomi.extension.en.vortexscans

import eu.kanade.tachiyomi.multisrc.iken.Iken
import keiyoushi.annotation.Source

@Source
abstract class VortexScans : Iken() {
    override val hideNovelsListedAsComics = true
    override val chapterPagesFromHtml = true
}
