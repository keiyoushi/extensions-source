package eu.kanade.tachiyomi.extension.pt.galaxscanlator

import eu.kanade.tachiyomi.multisrc.zeistmanga.ZeistManga
import keiyoushi.annotation.Source
import keiyoushi.network.rateLimit
import keiyoushi.utils.asJsoup
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import kotlin.time.Duration.Companion.seconds

@Source
abstract class GalaxScanlator : ZeistManga() {
    override fun OkHttpClient.Builder.configureClient() = rateLimit(5, 2.seconds)

    override val popularMangaSelector = "#PopularPosts2 article"
    override val popularMangaSelectorTitle = "h4"
    override val popularMangaSelectorUrl = "a"

    // The cover grid and the post body holding #synopsis and #extra-info are siblings inside #Blog1
    override val mangaDetailsSelector = "#Blog1"
    override val mangaDetailsSelectorThumbnail = "img[itemprop=image]"
    override val mangaDetailsSelectorGenres = "dt:contains(Gênero) + dd a[rel=tag]"
    override val mangaDetailsSelectorInfo = "#append-info > div, #extra-info > dl"
    override val mangaDetailsSelectorInfoTitle = "dt"
    override val mangaDetailsSelectorInfoDescription = "dd"

    override val useNewChapterFeed = true
    override val chapterCategory = "Chapter"
    override val pageListSelector = ".separator"

    override fun pageListParse(document: Document) = super.pageListParse(document.selectFirst("#zeist-raw-data")!!.text().asJsoup(baseUrl))

    override val hasFilters = true
    override val hasLanguageFilter = false
}
