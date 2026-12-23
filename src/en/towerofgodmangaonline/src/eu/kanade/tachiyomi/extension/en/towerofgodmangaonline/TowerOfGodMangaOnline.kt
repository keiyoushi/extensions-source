package eu.kanade.tachiyomi.extension.en.towerofgodmangaonline

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class TowerOfGodMangaOnline : MangaCatalog() {

    override val sourceList = listOf(
        Pair("Tower of God", "tower-of-god"),
    )

    // The only series, whose chapter list is on the homepage, which older library entries store as their URL
    override fun mangaSlug(url: String): String = "tower-of-god"

    override fun getMangaUrl(manga: SManga): String = baseUrl

    override fun mangaDetailsParse(document: Document): SManga = SManga.create().apply {
        title = "Tower of God"
        thumbnailUrl = document.selectFirst("meta[property='og:image']")?.attr("content")
        description = document.selectFirst("meta[property='og:description']")?.attr("content")
    }

    override fun chapterListSelector(): String = "a[href*='/manga/tower-of-god-chapter-']"

    override fun chapterFromElement(element: Element): SChapter = SChapter.create().apply {
        val href = element.attr("abs:href")
        val chapterNum = chapterNumberRegex.find(href)?.groupValues?.get(1) ?: "0"
        name = "Chapter $chapterNum"
        chapterNumber = chapterNum.toFloatOrNull() ?: 0f
        setUrlWithoutDomain(href)
    }

    override fun pageListParse(document: Document): List<Page> = document.select("img[src*='blogger.googleusercontent.com'], img[src*='bp.blogspot.com']")
        .map { it.attr("abs:src") }
        .filter { it.isNotBlank() }
        .distinct()
        .mapIndexed { index, url -> Page(index, imageUrl = url) }

    companion object {
        private val chapterNumberRegex = Regex("""chapter-(\d+)""")
    }
}
