package eu.kanade.tachiyomi.multisrc.keyoapp

import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

abstract class KeyoappLivewire : Keyoapp() {

    // ============================== Popular ==============================

    // The home page only renders a fixed top-N list, so use the paginated search listing sorted by popularity instead.
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = "$baseUrl/search".toHttpUrl().newBuilder()
            .addQueryParameter("sort", "popular")
            .addQueryParameter("page", page.toString())
            .build()
        return parseSearchManga(client.get(url, Fetch.DOCUMENT))
    }

    // =============================== Latest ==============================

    override suspend fun getLatestMangaList(page: Int) = latestUpdatesParse(client.get("$baseUrl/latest?page=$page", Fetch.DOCUMENT).asJsoup())

    // The next page link is only rendered while more chapters exist.
    override fun latestUpdatesNextPageSelector() = "a[href*='?page=']"

    // ============================== Search ===============================

    override suspend fun requestGeneres() = client.get("$baseUrl/search", Fetch.DOCUMENT)

    override fun parseGenres(document: Document) = document.select("[wire:model.live=genre] option:not(:contains(All))").associate {
        it.text() to it.attr("value")
    }

    override fun searchUrlBuilder(query: String, page: Int) = "$baseUrl/search".toHttpUrl().newBuilder().apply {
        if (page > 1) addQueryParameter("page", page.toString())
        if (query.isNotBlank()) {
            // The site answers 404 to title queries longer than 100 characters.
            addQueryParameter("title", query.take(100))
        }
    }

    override fun searchMangaSelector() = "main#main-content [wire:key*='serie']"

    override fun parseSearchManga(response: Response): MangasPage {
        val entries = response.asJsoup().select(searchMangaSelector())
        val mangas = entries.filterNot { it.isNovel() }.map(::popularMangaFromElement)
        return MangasPage(mangas, hasNextPage = entries.size >= 20)
    }

    // ====================== Details + Chapters ===========================

    override val altNameSelector: String = "details[data-testid=series-other-names] li.select-all"
    override val statusSelector = "a[aria-label=Status]"
    override val typeSelector = "a[aria-label=Type]"
    override val genreSelector = "div:has(>h1) a[href*='/genres/']"
    override val authorSelector = "dt:contains(Author) + dd"
    override val artistSelector = "dt:contains(Artist) + dd"
    override val paidChapterSelector = "img[alt~=Coin], img[src*=star-circle]"

    override fun chapterFromElement(element: Element): SChapter = super.chapterFromElement(element).apply {
        thumbnail = element.selectFirst("img[class*=aspect-]")?.absUrl("src")?.ifEmpty { null }
            ?.let { SChapter.Thumbnail(it, 4.0 / 3) }
    }

    // =============================== Pages ===============================

    override fun pageListParse(document: Document): List<Page> {
        val pagesJs = document.selectFirst("[x-data^=immersiveReader]")?.attr("x-data")
            ?.substringAfter("JSON.parse('", "")
            ?.substringBefore("')")
        if (pagesJs.isNullOrEmpty()) throw Exception("Log in via WebView and purchase this chapter to read.")
        // Wrapping in quotes unescapes the JS string literals into valid JSON.
        val pagesJson = "\"$pagesJs\"".parseAs<String>()
        return pagesJson.parseAs<List<PageDto>>().mapIndexed { i, page ->
            Page(i, imageUrl = page.path)
        }
    }

    // ============================= Utilities =============================

    // Covers are plain <img> tags since the site redesign.
    override fun Element.getImageUrl(selector: String): String? = selectFirst("img[alt$=' cover']")?.attr("abs:src")
}

@Serializable
private class PageDto(
    val path: String,
)
