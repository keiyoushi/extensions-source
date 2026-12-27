package eu.kanade.tachiyomi.extension.en.manhwatoons

import eu.kanade.tachiyomi.multisrc.madara.GenreRoute
import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.multisrc.madara.MadaraBase.ChapterMode
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.model.SManga
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseCount
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import kotlin.time.Duration.Companion.minutes

@Source
abstract class ManhwaToons : Madara() {
    override val chapterMode = ChapterMode.MangaAjax
    override val mangaSubString = "webtoon"
    override val genreDirectory = "webtoon-genre"

    override val mangaDetailsSelectorTitle = ".mt-detail-info h1"
    override val mangaDetailsSelectorThumbnail = ".mt-detail-cover img"
    override val mangaDetailsSelectorAuthor = ".mt-creators a[href*=/webtoon-author/]"
    override val mangaDetailsSelectorArtist = ".mt-creators a[href*=/webtoon-artist/]"
    override val mangaDetailsSelectorStatus = ".mt-information dt:containsOwn(Status) + dd"
    override val mangaDetailsSelectorGenre = ".mt-detail-genres a"
    override val seriesTypeSelector = ".mt-information dt:containsOwn(Type) + dd:not(:containsOwn(Updating))"

    // Leaves out the banner around some chapters, which is a dead link
    override val pageListParseSelector = "div.page-break:has(img[data-src*=/WP-manga/data/])"

    // A 16th chapter within a minute gets placeholder images
    override fun OkHttpClient.Builder.configureClient() = rateLimit(14, 1.minutes) {
        it.encodedPath.startsWith("/$mangaSubString/") && it.pathSegments.size == 4
    }

    override fun processThumbnail(url: String?, fromSearch: Boolean) = url?.withoutWordPressSize()

    override suspend fun fetchFilterData() = client.get("$baseUrl/?s=&post_type=wp-manga", Fetch.DOCUMENT).asJsoup()
        .select("select[name='genre[]'] option:not([value=''])")
        .map { GenreRoute(it.text(), it.attr("value"), "/$genreDirectory/${it.attr("value")}/") }
        .toJsonElement()

    override fun parseDetails(document: Document, id: String, preserveUrl: String?): SManga = super.parseDetails(document, id, preserveUrl).apply {
        altTitles = document.selectFirst(".mt-alternative p")?.text().orEmpty().split(" / ").filter { it != "N/A" }
        extraInfo = listOf(
            SManga.ExtraInfo("Released", document.selectFirst(".mt-information dt:containsOwn(Released) + dd:not(:containsOwn(Updating))")?.textOrNull()),
        )
        stats = SManga.Stats(views = document.selectFirst(".mt-detail-pills span:contains(views)")?.text()?.parseCount())
        rating = SManga.Rating.of(
            document.selectFirst(".mt-detail-rating strong")?.text()?.toDoubleOrNull()?.takeIf { it > 0 },
            max = 5,
            votes = document.selectFirst(".mt-detail-rating strong + span")?.text()?.parseCount(),
        )
    }

    // Doujinshi summaries end with an advert for the site
    override fun descriptionParagraphs(document: Document) = super.descriptionParagraphs(document)
        .map { it.substringBefore("Discover and read your favorite doujinshi") }
}
