package eu.kanade.tachiyomi.extension.en.athreascans

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.rateLimit
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class AthreaScans : MangaThemesia() {

    override fun OkHttpClient.Builder.configureClient() = rateLimit(2) { !it.encodedPath.startsWith("/wp-content/") }

    // The site answers 403 to the theme's view count request
    override val sendViewCount = false

    override fun searchMangaUrl(page: Int, query: String, filters: FilterList): HttpUrl.Builder {
        // Text queries use the site's search box, which matches ' and ’ literally and 10+ words as one phrase
        if (query.isNotEmpty()) {
            return baseUrl.toHttpUrl().newBuilder()
                .addPathSegments("page/$page/")
                .addQueryParameter("s", query.split(WORD_SEPARATOR).take(9).joinToString(" "))
        }

        return super.searchMangaUrl(page, query, filters).apply {
            filters.firstInstanceOrNull<GenreFilter>()?.state
                ?.filter { it.state }
                ?.forEach { addQueryParameter("genre[]", it.value) }
        }
    }

    override fun mangaDetailsParse(document: Document): SManga {
        val type = document.selectFirst(".asv-type")?.ownText()
        val status = document.selectFirst(".asv-status")?.ownText().parseStatus()
        val hasLockedChapters = document.selectFirst("#chapterlist li:not($FREE_CHAPTER)") != null

        return SManga(
            url = getUrlWithoutDomain(document.location()),
            title = document.selectFirst(".entry-title")!!.text(),
            altTitles = document.selectFirst(".asv-alternative")?.ownText()?.split(", ").orEmpty(),
            thumbnailUrl = document.selectFirst(".thumb img")?.absUrl("src"),
            // Completed, with chapters still behind coins
            status = if (status == SManga.Status.COMPLETED && hasLockedChapters) SManga.Status.PUBLISHING_FINISHED else status,
            originalLanguage = when (type) {
                "Manga" -> "ja"
                "Manhwa" -> "ko"
                "Manhua" -> "zh"
                else -> null
            },
            genres = listOfNotNull(type) + document.select(".seriestugenre a").eachText(),
            description = MarkdownDescription.Builder()
                .description(document.selectFirst(".entry-content[itemprop=description]"))
                .build(),
            extraInfo = listOf(SManga.ExtraInfo("Released", document.selectFirst(".asv-released")?.ownText())),
        )
    }

    override fun chapterListSelector() = "#chapterlist li$FREE_CHAPTER"

    override fun chapterFromElement(element: Element) = SChapter(
        url = getUrlWithoutDomain(element.selectFirst(".eph-num a")!!.absUrl("href")),
        name = element.selectFirst(".chapternum")!!.text(),
        number = element.attr("data-num").toDoubleOrNull(),
        dateUpload = element.selectFirst(".chapterdate")?.text().parseChapterDate(),
        thumbnail = element.selectFirst(".ats-ch-art img")?.let { SChapter.Thumbnail(it.absUrl("src"), 4.0 / 3) },
    )

    override fun pageListParse(document: Document) = super.pageListParse(document)
        .map { Page(it.index, url = document.location(), imageUrl = it.imageUrl) }

    // The site refuses some images without the chapter page as referer
    override fun getImageRequest(page: Page): Request = super.getImageRequest(page).newBuilder()
        .fetch(Fetch.IMAGE.from(page.url))
        .build()

    // The site's type values are lowercase
    override val typeFilterOptions = super.typeFilterOptions
        .map { (name, value) -> name to value.lowercase() }
        .toTypedArray()

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = mutableListOf<Filter<*>>(
            Filter.Header("Filters are ignored with a text search"),
            StatusFilter(intl["status_filter_title"], statusOptions),
            TypeFilter(intl["type_filter_title"], typeFilterOptions),
            OrderByFilter(intl["order_by_filter_title"], orderByFilterOptions, "popular"),
        )

        data?.parseAs<List<GenreData>>()?.let { genres ->
            filters += GenreFilter(intl["genre_filter_title"], genres.map { GenreCheckBox(it.name, it.value) })
        }

        return FilterList(filters)
    }

    companion object {
        private val WORD_SEPARATOR = Regex("""[\s'’]+""")

        // Coin-locked rows have a link without href, or carry data-athlc-amount
        private const val FREE_CHAPTER = ":has(.eph-num a[href]):not(:has([data-athlc-amount]))"
    }
}
