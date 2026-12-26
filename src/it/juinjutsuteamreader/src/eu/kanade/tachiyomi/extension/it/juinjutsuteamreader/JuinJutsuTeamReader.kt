package eu.kanade.tachiyomi.extension.it.juinjutsuteamreader

import eu.kanade.tachiyomi.multisrc.foolslide.FoolSlide
import keiyoushi.annotation.Source
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class JuinJutsuTeamReader : FoolSlide() {

    override fun popularMangaSelector() = "div.series_element"

    override fun searchMangaSelector() = popularMangaSelector()

    // The search results show their cover, as the directory does
    override fun searchMangaFromElement(element: Element): SManga = popularMangaFromElement(element)

    override suspend fun mangaDetailsParse(document: Document): SManga {
        val info = document.selectFirst("div.info_comic")!!
        return SManga(
            url = getUrlWithoutDomain(document.location()),
            title = document.selectFirst("div.title_high")!!.text(),
            thumbnailUrl = document.selectFirst("div.thumbnail_comic img")?.absUrl("src")?.replace("/thumb_", "/"),
            author = info.fact("autore"),
            artist = info.fact("artista"),
            description = MarkdownDescription.Builder()
                .description(info.fact("trama")?.replace(SEARCH_KEYWORDS, ""))
                .build(),
        )
    }

    private fun Element.fact(name: String): String? = selectFirst("div.$name")?.wholeOwnText()?.trim()?.removePrefix(":")?.trim()

    // Chapters named with digits only stay out of the list
    override fun chapterListSelector() = """div.group_comic div.element:not(:has(a[title]:matchesOwn(^\d+$)))"""

    override fun chapterFromElement(element: Element): SChapter = super.chapterFromElement(element).apply {
        val (volumeNumber, chapterNumber, part) = CHAPTER_PATH.find(url)!!.destructured
        volume = volumeNumber.toInt().takeIf { it > 0 }
        number = "$chapterNumber.${part.ifEmpty { "0" }}".toDouble()
    }

    companion object {
        // "/read/<series>/it/<volume>/<chapter>/", then the part of a split chapter
        private val CHAPTER_PATH = Regex("""/read/[^/]+/it/(\d+)/(\d+)/(?:(\d+)/)?""")

        // The line of keywords the site adds under its summaries
        private val SEARCH_KEYWORDS = Regex("""^Capitoli .+ ITA, .*""", RegexOption.MULTILINE)
    }
}
