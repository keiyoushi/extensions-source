package eu.kanade.tachiyomi.extension.en.mangaforfreecom

import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import keiyoushi.annotation.Source

@Source
abstract class Mangaforfreecom : MadaraNoAjax() {
    override val chapterMode = ChapterMode.MangaAjaxPaginated
}
