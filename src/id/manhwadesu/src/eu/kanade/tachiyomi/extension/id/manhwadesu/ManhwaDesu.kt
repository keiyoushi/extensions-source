package eu.kanade.tachiyomi.extension.id.manhwadesu

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import keiyoushi.annotation.Source
import keiyoushi.network.rateLimit
import keiyoushi.utils.tryParse
import okhttp3.OkHttpClient
import org.jsoup.nodes.Element
import kotlin.time.Instant

@Source
abstract class ManhwaDesu : MangaThemesia() {
    override val mangaUrlDirectory = "/komik"

    override fun OkHttpClient.Builder.configureClient() = rateLimit(4)

    override fun searchMangaSelector() = ".listupd article.md-card"

    override val seriesDetailsSelector = "article.md-series"
    override val seriesAuthorSelector = ".md-sh-by strong"
    override val seriesArtistSelector = ".md-dl dt:contains(Artist) + dd"

    // .md-sh-syn cuts long descriptions
    override val seriesDescriptionSelector = ".md-syn"
    override val seriesAltNameSelector = ".md-sh-alt"
    override val seriesGenreSelector = ".md-sh-genres a"
    override val seriesStatusSelector = ".md-pill-st"
    override val seriesThumbnailSelector = ".md-sh-cover img"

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
