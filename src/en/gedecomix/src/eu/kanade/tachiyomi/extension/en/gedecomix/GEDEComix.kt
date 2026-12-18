package eu.kanade.tachiyomi.extension.en.gedecomix

import eu.kanade.tachiyomi.multisrc.madara.GenreRoute
import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.asJsoup
import keiyoushi.utils.toJsonElement
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class GEDEComix : Madara() {
    override val mangaSubString = "porncomic"
    override val genreDirectory = "comics-genre"
    override val mangaDetailsSelectorTitle = ".mc-hero__title"
    override val mangaDetailsSelectorAuthor = ".mc-terms a[href*='/comics-author/']"
    override val mangaDetailsSelectorArtist = ".mc-terms a[href*='/comics-artist/']"
    override val mangaDetailsSelectorStatus = ".mc-hero__chips .mc-tag--status"
    override val mangaDetailsSelectorDescription = ".mc-summary__text"
    override val mangaDetailsSelectorThumbnail = ".mc-hero__cover img"
    override val mangaDetailsSelectorGenre = ".mc-terms a[href*='/comics-genre/']"
    override val mangaDetailsSelectorTag = ".mc-terms a[href*='/comics-tag/']"
    override val altNameSelector = ".mc-hero__alt"
    override val chapterMode = ChapterMode.MangaAjax
    override val chapterDateSelector = "span.chapter-release-date .timediff"
    override val pageListParseSelector = ".mc-rpage"

    override fun archiveManga(element: Element, id: String): SManga? = super.archiveManga(element, id)?.apply {
        element.selectFirst("img:not([data-eio])")?.let {
            thumbnailUrl = imageFromElement(it)
        }
    }

    override fun parseChapterList(document: Document, mangaPath: String): List<SChapter> {
        val chapters = super.parseChapterList(document, mangaPath)
        val names = chapters.mapTo(HashSet()) { it.name }
        return chapters.onEach {
            if ("${it.name} 2" in names) it.chapterNumber = 1f
        }
    }

    override suspend fun fetchFilterData() = client.get("$baseUrl/?s=&post_type=wp-manga", Fetch.DOCUMENT).asJsoup()
        .select("#mc-filter label:has(input[name='genre[]'])")
        .map { element ->
            val slug = element.selectFirst("input")!!.attr("value")
            GenreRoute(element.selectFirst(".mc-check__box")!!.ownText(), slug, "/$genreDirectory/$slug/")
        }.toJsonElement()
}
