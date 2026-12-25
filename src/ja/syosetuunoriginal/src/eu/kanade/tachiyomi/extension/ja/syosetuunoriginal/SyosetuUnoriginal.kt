package eu.kanade.tachiyomi.extension.ja.syosetuunoriginal

import eu.kanade.tachiyomi.multisrc.zing.Zing
import keiyoushi.annotation.Source
import keiyoushi.source.model.MangasPage

@Source
abstract class SyosetuUnoriginal : Zing() {
    override val mangaSubString = "manga"

    override val chapterListSelector = ".chapter-box h3 a"

    override val supportsLatest = false

    // The home page's latest updates grid, the site's only paginated list
    override suspend fun getPopularMangaList(page: Int): MangasPage = super.getLatestMangaList(page)
}
