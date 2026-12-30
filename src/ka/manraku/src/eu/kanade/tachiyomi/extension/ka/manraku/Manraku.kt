package eu.kanade.tachiyomi.extension.ka.manraku

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import keiyoushi.annotation.Source
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import org.jsoup.nodes.Document

@Source
abstract class Manraku : MangaThemesia() {

    override val seriesStatusSelector = ".tsinfo .imptdt:contains(სტატუსი) i"
    override val seriesTypeSelector = ".tsinfo .imptdt:contains(ტიპი) a"
    override val seriesAuthorSelector = ".tsinfo .imptdt:contains(ავტორი) i"
    override val seriesArtistSelector = ".tsinfo .imptdt:contains(მხატვარი) i"

    // Novel chapters have no images
    override fun searchMangaSelector() = ".listupd .bs .bsx:not(:has(.novelabel))"

    override fun mangaDetailsParse(document: Document): SManga {
        // "Start from the first chapter" link
        document.select("$seriesDescriptionSelector > p:has(a)").remove()
        return super.mangaDetailsParse(document).apply {
            description = MarkdownDescription.Builder()
                .description(document.selectFirst(seriesDescriptionSelector))
                .build()
            rating = SManga.Rating.of(document.selectFirst("[itemprop=ratingValue]")?.text()?.toDoubleOrNull(), max = 10)
        }
    }
}
