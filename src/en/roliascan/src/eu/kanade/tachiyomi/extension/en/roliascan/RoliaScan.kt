package eu.kanade.tachiyomi.extension.en.roliascan

import eu.kanade.tachiyomi.multisrc.mangataro.MangaTaro
import keiyoushi.annotation.Source
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter

@Source
abstract class RoliaScan : MangaTaro() {

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (chapter.url.endsWith("/")) throw Exception("Refresh Manga to update information about chapters")
        return super.getPageList(chapter)
    }
}
