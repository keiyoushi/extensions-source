package eu.kanade.tachiyomi.extension.pt.soloscanlator

import eu.kanade.tachiyomi.multisrc.zeistmanga.ZeistManga
import keiyoushi.annotation.Source
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import okhttp3.Response
import org.jsoup.nodes.Document

@Source
abstract class SoloScanlator : ZeistManga() {

    override val popularMangaSelector = "div.PopularPosts article"
    override val popularMangaSelectorTitle = "h3 a"
    override val popularMangaSelectorUrl = "h3 a"

    // Blogger adds ?m=1 to the links of its mobile pages
    override fun parsePopularManga(response: Response): MangasPage = super.parsePopularManga(response).apply {
        mangas.forEach { it.url = it.url.substringBefore('?') }
    }

    override val mangaDetailsSelector = "#Blog1"
    override val mangaDetailsSelectorThumbnail = "img[itemprop=image]"
    override val mangaDetailsSelectorGenres = "dt:contains(Type) + dd a, dt:contains(Genre) + dd a"
    override val mangaDetailsSelectorInfo = "#extra-info > *"
    override val mangaDetailsSelectorInfoTitle = "dt"
    override val mangaDetailsSelectorInfoDescription = "dd, .dt"

    override fun mangaDetailsParse(document: Document): SManga = super.mangaDetailsParse(document).apply {
        // The id isn't spelled the same from one series to the next, and some have the summary twice
        description = MarkdownDescription.Builder().description(document.select("[id~=(?i)^(sinop|synop|descri)]").last()).build()
        author = author.known()
        artist = artist.known()
        altTitles = listOfNotNull(document.selectFirst("#extra-info > :contains(Alternativo)")?.select(mangaDetailsSelectorInfoDescription)?.text())
        rating = SManga.Rating.of(document.selectFirst("[itemprop=ratingValue]")?.text()?.toDoubleOrNull(), max = 10)
        extraInfo = listOf(
            SManga.ExtraInfo("Publicado", document.select("#extra-info > :matches(^(Publi|Lançamento))").select(mangaDetailsSelectorInfoDescription).text().known()),
        )
    }

    private fun String?.known() = this?.takeUnless { it.isBlank() || it == "?" }

    override val pageListSelector = "#reader div.separator"
}
