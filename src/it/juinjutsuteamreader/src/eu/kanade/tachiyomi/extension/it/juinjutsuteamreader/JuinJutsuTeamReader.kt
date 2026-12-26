package eu.kanade.tachiyomi.extension.it.juinjutsuteamreader

import eu.kanade.tachiyomi.multisrc.foolslide.FoolSlide
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class JuinJutsuTeamReader : FoolSlide() {
    private val numberOnlyRegex = Regex("""\d+""")

    private val chapterNumberRegex = Regex("""/(\d+(?:\.\d+)?)/(?:\d+/)?$""")

    override fun popularMangaSelector() = "div.series_element"

    override fun searchMangaSelector() = popularMangaSelector()

    // The search results show their cover, as the directory does
    override fun searchMangaFromElement(element: Element): SManga = popularMangaFromElement(element)

    override fun chapterListSelector() = "div.group_comic div.element"

    override fun chapterFromElement(element: Element): SChapter = super.chapterFromElement(element).apply {
        chapterNumberRegex.find(url)?.groupValues?.get(1)?.toFloatOrNull()?.let {
            chapterNumber = it
        }
    }

    override suspend fun getMangaUpdate(manga: SManga, chapters: List<SChapter>, fetchDetails: Boolean, fetchChapters: Boolean): SMangaUpdate {
        val document: Document? = if (fetchDetails || fetchChapters) {
            client.get(baseUrl + manga.url, adultHeaders, Fetch.DOCUMENT).asJsoup()
        } else {
            null
        }

        val sManga = if (fetchDetails) {
            mangaDetailsParse(document!!).apply { url = manga.url }
        } else {
            manga
        }

        val sChapters = if (fetchChapters) {
            document!!.select(chapterListSelector())
                .map { chapterFromElement(it) }
                .filter { !it.name.trim().matches(numberOnlyRegex) }
        } else {
            chapters
        }

        return SMangaUpdate(sManga, sChapters)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(baseUrl + chapter.url, adultHeaders, Fetch.DOCUMENT).asJsoup()
        return pageListParse(document)
    }
}
