package eu.kanade.tachiyomi.extension.zh.manhuadui

import eu.kanade.tachiyomi.multisrc.sinmh.SinMH
import keiyoushi.annotation.Source
import keiyoushi.source.model.SChapter

// This site blocks IP outside China
@Source
abstract class YKMH : SinMH() {

    override fun List<SChapter>.sortedDescending() = this
}
