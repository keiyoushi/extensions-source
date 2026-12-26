package eu.kanade.tachiyomi.extension.en.mangafree

import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import keiyoushi.annotation.Source

@Source
abstract class Eggplants : MadaraNoAjax() {
    override val chapterMode = ChapterMode.MangaAjax
}
