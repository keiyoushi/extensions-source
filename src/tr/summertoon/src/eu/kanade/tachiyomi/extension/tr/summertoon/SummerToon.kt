package eu.kanade.tachiyomi.extension.tr.summertoon

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.rateLimit
import keiyoushi.source.model.Page
import keiyoushi.source.model.SManga
import keiyoushi.utils.parseCount
import keiyoushi.utils.tryParse
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Source
abstract class SummerToon : MangaThemesia() {
    override fun OkHttpClient.Builder.configureClient() = rateLimit(1, 1.seconds)

    // The series list ignores the title, only the site search reads it
    override fun searchMangaUrl(page: Int, query: String, filters: FilterList): HttpUrl.Builder {
        if (query.isEmpty()) return super.searchMangaUrl(page, query, filters)
        return baseUrl.toHttpUrl().newBuilder().apply {
            if (page > 1) addPathSegments("page/$page/")
            addQueryParameter("s", query)
            addQueryParameter("post_type", "wp-manga")
        }
    }

    override val statusOptions = arrayOf(
        intl["status_filter_option_all"] to "",
        "Güncel" to "current",
        "Tamamlandı" to "completed",
        "Sezon Finali" to "season_final",
        "Bırakıldı" to "dropped",
    )

    override val typeFilterOptions = arrayOf(
        intl["type_filter_option_all"] to "",
        intl["type_filter_option_manga"] to "manga",
        intl["type_filter_option_manhwa"] to "manhwa",
        intl["type_filter_option_manhua"] to "manhua",
    )

    override val orderByFilterOptions = arrayOf(
        intl["order_by_filter_default"] to "",
        intl["order_by_filter_az"] to "title",
        intl["order_by_filter_za"] to "titlereverse",
        intl["order_by_filter_latest_update"] to "update",
        intl["order_by_filter_latest_added"] to "added",
        intl["order_by_filter_popular"] to "popular",
    )

    // The value comes after an icon that is also an <i>
    override val seriesStatusSelector = ".tsinfo .imptdt:contains(Durum) > i"

    override fun String?.parseStatus() = when (this?.lowercase()) {
        "devam ediyor", "güncel" -> SManga.Status.ONGOING
        "tamamlandı" -> SManga.Status.COMPLETED
        "sezon finali" -> SManga.Status.ON_HIATUS
        "bırakıldı" -> SManga.Status.DROPPED
        else -> SManga.Status.UNKNOWN
    }

    // The site's tags are search keywords
    override val seriesGenreSelector = ".mauve-series-genres a[href*=/manga-genre/]"

    override fun mangaDetailsParse(document: Document) = super.mangaDetailsParse(document).apply {
        stats = SManga.Stats(
            views = document.selectFirst(".mauve-info-views > i")?.text()?.parseCount(),
            followers = document.selectFirst(".bmc")?.text()?.parseCount(),
        )
    }

    override fun chapterFromElement(element: Element) = super.chapterFromElement(element).apply {
        dateUpload = Instant.tryParse(element.selectFirst("time.chapterdate")?.attr("datetime"))
    }

    // Members-only chapters show a sign-in prompt in place of the pages
    override fun pageListParse(document: Document): List<Page> {
        if (document.selectFirst("#readerarea .wmcp-paywall-wrapper") != null) return emptyList()
        return super.pageListParse(document)
    }
}
