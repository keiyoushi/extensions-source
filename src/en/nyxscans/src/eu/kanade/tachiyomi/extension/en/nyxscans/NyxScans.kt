package eu.kanade.tachiyomi.extension.en.nyxscans

import eu.kanade.tachiyomi.multisrc.iken.Iken
import keiyoushi.annotation.Source

@Source
abstract class NyxScans : Iken() {
    override val hideNovelsListedAsComics = true
    override val chapterPagesFromHtml = true
}
