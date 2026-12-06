package eu.kanade.tachiyomi.extension.zh.jiuermanhua

import eu.kanade.tachiyomi.multisrc.sinmh.SinMH
import keiyoushi.annotation.Source
import keiyoushi.source.model.SChapter

@Source
abstract class JiuerManhua : SinMH() {

    override val mobileUrl = "http://h5.92mh.com"

    override fun pageListUrl(chapter: SChapter) = baseUrl + chapter.url
}
