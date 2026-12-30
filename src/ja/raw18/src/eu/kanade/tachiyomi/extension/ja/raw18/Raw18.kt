package eu.kanade.tachiyomi.extension.ja.raw18

import eu.kanade.tachiyomi.multisrc.wpcomics.WPComics
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SManga
import keiyoushi.utils.escapeMarkdown
import keiyoushi.utils.parseCount
import keiyoushi.utils.textOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class Raw18 : WPComics() {

    override val dateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'", Locale.JAPANESE)

    override val gmtOffset = null
    override val searchPath = "search/manga"
    override val mangaUrlDirectory = "manga"

    override val genresUrlDelimiter = "="

    override fun popularMangaSelector() = "div.items .item"

    override fun popularMangaNextPageSelector() = "ul.pagination li.active + li a.page-link"

    override fun searchMangaSelector() = popularMangaSelector()

    override fun mangaDetailsParse(document: Document) = super.mangaDetailsParse(document).apply {
        author = author?.takeIf { it != "更新中" }
        altTitles = listOfNotNull(document.selectFirst("li.othername p:not(.name)")?.textOrNull())
        rating = SManga.Rating.of(
            document.selectFirst("[itemprop=ratingValue]")?.text()?.toDoubleOrNull(),
            5,
            document.selectFirst("[itemprop=ratingCount]")?.text()?.toIntOrNull(),
        )
        stats = SManga.Stats(
            views = document.selectFirst("ul.list-info li:has(.fa-eye) p:not(.name)")?.text()?.parseCount(),
            followers = document.selectFirst(".follow b")?.text()?.parseCount(),
        )
        // The second one lists search keywords
        description = document.selectFirst("div.detail-content")?.select("p")?.text()?.escapeMarkdown()
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/search/manga".toHttpUrl().newBuilder().apply {
            filters.forEach { filter ->
                when (filter) {
                    is GenreFilter -> filter.toUriPart()?.let { addQueryParameter("genre", it) }
                    is SortFilter -> filter.toUriPart()?.let { addQueryParameter("sort", it) }
                    else -> {}
                }
            }
            addQueryParameter(queryParam, query)
            addQueryParameter("page", page.toString())
        }.build()

        return parseMangaPage(client.get(url, Fetch.DOCUMENT), searchMangaSelector(), ::searchMangaFromElement)
    }

    // The site marks every series as ongoing, so there is no status to filter by
    override fun getFilterList(genres: List<Pair<String?, String>>) = FilterList(
        buildList {
            add(SortFilter("並び替え", getSortList()))
            if (genres.isNotEmpty()) add(GenreFilter(intl["GENRE"], genres))
        },
    )

    override fun getSortList(): List<Pair<String?, String>> = listOf(
        Pair(null, "更新日時"),
        Pair("15", "新作"),
        Pair("10", "閲覧数"),
        Pair("20", "お気に入り"),
        Pair("30", "章の数"),
    )
}
