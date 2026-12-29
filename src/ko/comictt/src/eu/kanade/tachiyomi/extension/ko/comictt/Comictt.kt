package eu.kanade.tachiyomi.extension.ko.comictt

import eu.kanade.tachiyomi.multisrc.ddtoon.DDToon
import eu.kanade.tachiyomi.multisrc.ddtoon.GenreFilter
import eu.kanade.tachiyomi.multisrc.ddtoon.StatusFilter
import eu.kanade.tachiyomi.multisrc.ddtoon.UriPartFilter
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class Comictt : DDToon() {

    override val mangaListSelector = ".manga-card"

    override fun mangaFromElement(element: Element): SManga {
        // The card tags genres as "판타지/로맨스"
        val genres = element.selectFirst(".manga-genre")?.text()?.split('/')?.map(String::trim)?.filter(String::isNotEmpty).orEmpty()
        return SManga(
            // The card has no link: its id sits in the onclick's /mview1.php?id=...
            url = ID_REGEX.find(element.attr("onclick"))!!.groupValues[1],
            // The title carries an "UP" badge span
            title = element.selectFirst(".manga-title")!!.ownText(),
            thumbnailUrl = element.selectFirst("img")?.absUrl("data-original"),
            // Completed series carry a "완결" badge; others show a recency marker
            status = if (element.selectFirst(".up-badge")?.text() == "완결") SManga.Status.COMPLETED else SManga.Status.ONGOING,
            contentRating = genres.toContentRating(),
            genres = genres,
        )
    }

    override fun parseDetails(manga: SManga, document: Document): SManga {
        val info = document.selectFirst(".episode-info-inner")!!
        val title = info.selectFirst(".episode-title")!!.text()
        val genres = info.selectFirst(".episode-genre")?.toGenres().orEmpty()
        return SManga(
            url = manga.url,
            title = title,
            thumbnailUrl = info.selectFirst(".episode-thumbnail img")?.absUrl("src"),
            status = manga.status,
            contentRating = genres.toContentRating(),
            description = MarkdownDescription.Builder()
                // The synopsis is often just the title repeated
                .description(info.selectFirst(".episode-synopsis")?.text()?.takeIf { it != title })
                .build(),
            genres = genres,
        )
    }

    // The detail page tags genres as "#판타지 #액션"
    private fun Element.toGenres() = text().split(' ').map { it.removePrefix("#") }.filter(String::isNotEmpty)

    override val chapterListSelector = ".episode-list a[href*=mview2.php]"
    override val chapterNameSelector = ".episode-number"
    override val chapterDateSelector = ".episode-date"

    override fun popularSortFilter(): UriPartFilter = SortFilter(popular = true)

    override fun getFilters(): FilterList = FilterList(
        Filter.Header("검색어 입력 시 필터는 무시됩니다"),
        SortFilter(popular = true),
        StatusFilter(),
        GenreFilter(),
        DayFilter(),
    )

    companion object {
        private val ID_REGEX = Regex("""id=(\d+)""")
    }
}
