package eu.kanade.tachiyomi.extension.id.manhwadesu

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseCount
import keiyoushi.utils.tryParse
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.time.Instant

@Source
abstract class ManhwaDesu : MangaThemesia() {
    override val mangaUrlDirectory = "/komik"

    override fun OkHttpClient.Builder.configureClient() = rateLimit(4)

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (url.pathSegments[0] == mangaUrlDirectory.drop(1)) return super.getMangaByUrl(url)
        // A chapter page links to its series
        val series = client.get(url, Fetch.DOCUMENT).asJsoup().selectFirst("a.md-rhead-series") ?: return null
        return super.getMangaByUrl(series.absUrl("href").toHttpUrl())
    }

    override fun searchMangaSelector() = ".listupd article.md-card"

    override val seriesDetailsSelector = "article.md-series"
    override val seriesAuthorSelector = ".md-sh-by strong"
    override val seriesArtistSelector = ".md-dl dt:contains(Artist) + dd"
    override val seriesGenreSelector = ".md-sh-genres a"
    override val seriesStatusSelector = ".md-pill-st"
    override val seriesThumbnailSelector = ".md-sh-cover img"

    override fun mangaDetailsParse(document: Document) = super.mangaDetailsParse(document).apply {
        // The header's synopsis cuts long descriptions
        description = MarkdownDescription.Builder()
            .description(document.selectFirst(".md-syn"))
            .build()
        altTitles = document.select(".md-chip-flat").map { it.text() }
        rating = SManga.Rating.of(document.selectFirst("[itemprop=ratingValue]")?.attr("content")?.toDoubleOrNull(), 10)
        stats = SManga.Stats(views = document.selectFirst(".md-stat .ts-views-count")?.text()?.replace("jt", "M")?.replace("rb", "K")?.parseCount())
        extraInfo = listOf(SManga.ExtraInfo("Rilis", document.selectFirst(".md-dl dt:contains(Rilis) + dd")?.text()))
        originalLanguage = when (document.selectFirst(".md-dl dt:contains(Tipe) + dd")?.text()) {
            "Manga" -> "ja"
            "Manhwa" -> "ko"
            "Manhua" -> "zh"
            else -> null
        }
    }

    override val statusOptions = arrayOf(
        intl["status_filter_option_all"] to "",
        intl["status_filter_option_ongoing"] to "ongoing",
        intl["status_filter_option_completed"] to "completed",
        intl["status_filter_option_hiatus"] to "hiatus",
    )

    // The page also carries a hidden `{{number}}` template row outside #chapterlist.
    override fun chapterListSelector() = "#chapterlist li"

    override fun chapterFromElement(element: Element) = super.chapterFromElement(element).apply {
        dateUpload = Instant.tryParse(element.selectFirst("time.chapterdate")?.attr("datetime"))
    }

    override fun Element.imgAttr(): String {
        attributes()
            .find { it.key.endsWith("original-src") }
            ?.let { return absUrl(it.key) }

        return when {
            hasAttr("data-lazy-src") -> attr("abs:data-lazy-src")
            hasAttr("data-src") -> attr("abs:data-src")
            else -> attr("abs:src")
        }
    }
}
