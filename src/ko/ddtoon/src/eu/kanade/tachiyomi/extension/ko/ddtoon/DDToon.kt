package eu.kanade.tachiyomi.extension.ko.ddtoon

import eu.kanade.tachiyomi.multisrc.ddtoon.GenreFilter
import eu.kanade.tachiyomi.multisrc.ddtoon.StatusFilter
import eu.kanade.tachiyomi.multisrc.ddtoon.UriPartFilter
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import eu.kanade.tachiyomi.multisrc.ddtoon.DDToon as DDToonTheme

@Source
abstract class DDToon : DDToonTheme() {

    override val mangaListSelector = ".fmans_webtoon-list li a[href*=mview1.php]"

    override fun mangaFromElement(element: Element): SManga {
        val genres = element.selectFirst(".fmans_subject + p").toGenres()
        return SManga(
            url = element.absUrl("href").toHttpUrl().queryParameter("id")!!,
            // Titles carry a hidden suffix in a span
            title = element.selectFirst(".fmans_subject")!!.ownText(),
            thumbnailUrl = element.selectFirst("img")?.absUrl("data-original"),
            status = if (element.selectFirst(".fmans_badge")?.text() == "완결") SManga.Status.COMPLETED else SManga.Status.ONGOING,
            contentRating = genres.toContentRating(),
            genres = genres,
        )
    }

    override fun parseDetails(manga: SManga, document: Document): SManga {
        val info = document.selectFirst(".fmans_text-box")!!
        val title = info.selectFirst("h1")!!.ownText()
        val genres = info.selectFirst(".fmans_sub").toGenres()
        return SManga(
            url = manga.url,
            title = title,
            thumbnailUrl = document.selectFirst(".fmans_img-box img")?.absUrl("src"),
            // Only the lists tell a completed series
            status = manga.status,
            contentRating = genres.toContentRating(),
            description = MarkdownDescription.Builder()
                .description(info.selectFirst(".fmans_txt")?.text()?.takeIf { it != title })
                .build(),
            genres = genres,
        )
    }

    private fun Element?.toGenres() = this?.ownText()?.split('/')?.map(String::trim)?.filter(String::isNotEmpty).orEmpty()

    override val chapterListSelector = ".fmans_webtoon-bbs-list li a[href*=mview2.php]"
    override val chapterNameSelector = ".fmans_subject"
    override val chapterDateSelector = ".fmans_date"

    override fun popularSortFilter(): UriPartFilter = SortFilter(popular = true)

    override fun getFilters(): FilterList = FilterList(
        Filter.Header("검색어 입력 시 필터는 무시됩니다"),
        Filter.Header("완결 목록에서는 요일과 초성이 무시됩니다"),
        SortFilter(popular = true),
        StatusFilter(),
        GenreFilter(),
        DayFilter(),
        InitialFilter(),
    )
}
