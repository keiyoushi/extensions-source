package eu.kanade.tachiyomi.extension.zh.miwumanhua

import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import keiyoushi.annotation.Source
import java.time.format.DateTimeFormatter

@Source
abstract class MiwuManhua : MadaraNoAjax() {
    // Archive cards expose series URLs, but no WordPress post IDs.
    override val supportsPostId = false
    override val mangaSubString = "manhwa"
    override val genreDirectory = "genre"

    override fun archiveSelector() = "article.mkjp-sr__item"
    override val archiveUrlSelector = ".mkjp-sr__title a"

    override val mangaDetailsSelectorTitle = ".mkjp-mh__title"
    override val mangaDetailsSelectorAuthor = ".mkjp-mh__by a"
    override val mangaDetailsSelectorStatus = ".mkjp-mh__badge"
    override val mangaDetailsSelectorDescription = ".mkjp-summary__text"
    override val mangaDetailsSelectorThumbnail = ".mkjp-mh__cover img"
    override val mangaDetailsSelectorGenre = ".mkjp-mh__genres a"
    override val seriesTypeSelector = ".mkjp-mh__type"
    override val altNameSelector = ".post-content_item:has(.summary-heading:contains(别名)) .summary-content"

    override fun chapterListSelector() = "li.mkjp-chapter"
    override val chapterUrlSelector = ".mkjp-chapter__text > a"
    override val chapterDateSelector = ".chapter-release-date > i"
    override val chapterDateFormat = DateTimeFormatter.ISO_LOCAL_DATE

    override val completedStatus = super.completedStatus + "完结"
    override val filterGenresSelector = ".mkjp-sr__meta"
}
