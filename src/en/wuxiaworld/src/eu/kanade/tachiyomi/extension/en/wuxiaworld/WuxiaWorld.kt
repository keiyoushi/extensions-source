package eu.kanade.tachiyomi.extension.en.wuxiaworld

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source

@Source
abstract class WuxiaWorld : Madara() {
    override val mangaSubString = "novel"
    override val chapterMode = ChapterMode.MangaAjax

    protected override fun archiveSelector() = "div.group.relative.block"
    protected override val archiveUrlSelector = "a.absolute.inset-0.z-[1]"
}
