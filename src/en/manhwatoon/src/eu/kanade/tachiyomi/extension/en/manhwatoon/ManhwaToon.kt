package eu.kanade.tachiyomi.extension.en.manhwatoon

import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.multisrc.madara.MadaraBase.ChapterMode
import keiyoushi.annotation.Source

@Source
abstract class ManhwaToon : Madara() {
    override val chapterMode = ChapterMode.MangaAjax

    // The site's "ember" child theme drops data-post-id from its cards
    override val supportsPostId = false
    override val mangaSubString = "manhwa"
    override val genreDirectory = "manhwa-genre"

    override fun archiveSelector() = "article.ember-card"
    override val archiveUrlSelector = "h3 a"

    override val mangaDetailsSelectorTitle = ".mt-detail-info h1"
    override val mangaDetailsSelectorThumbnail = ".mt-detail-cover img"
    override val mangaDetailsSelectorAuthor = ".mt-creators a[href*=/manhwa-author/]"
    override val mangaDetailsSelectorArtist = ".mt-creators a[href*=/manhwa-artist/]"
    override val mangaDetailsSelectorStatus = ".mt-information dt:containsOwn(Status) + dd"
    override val mangaDetailsSelectorGenre = ".mt-detail-genres a"
    override val seriesTypeSelector = ".mt-information dt:containsOwn(Type) + dd"
    override val altNameSelector = "details.mt-alternative p"
}
