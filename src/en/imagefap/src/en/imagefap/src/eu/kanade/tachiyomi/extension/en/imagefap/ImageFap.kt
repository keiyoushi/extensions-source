package eu.kanade.tachiyomi.extension.en.imagefap

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.ParsedHttpSource
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

class ImageFap : ParsedHttpSource() {

    override val name = "ImageFap"
    override val baseUrl = "https://imagefap.com"
    override val lang = "en"
    override val supportsLatest = true

    override fun headersBuilder(): Headers.Builder = super.headersBuilder()
        .add("Referer", "$baseUrl/")

    // 1. Popular Galleries
    override fun popularMangaRequest(page: Int): Request =
        GET("$baseUrl/gallery.php?page=${page - 1}", headers)

    override fun popularMangaSelector(): String = "table.blk_galleries tr[id^=gid-]"

    override fun popularMangaFromElement(element: Element): SManga = SManga.create().apply {
        val link = element.selectFirst("a.gal_title")!!
        title = link.text()
        setUrlWithoutDomain(link.attr("href"))
        thumbnail_url = element.selectFirst("img")?.attr("abs:src")
    }

    override fun popularMangaNextPageSelector(): String? = "a.link3:contains(next)"

    // 2. Latest Galleries
    override fun latestUpdatesRequest(page: Int): Request =
        GET("$baseUrl/gallery.php?type=1&page=${page - 1}", headers)

    override fun latestUpdatesSelector(): String = popularMangaSelector()
    override fun latestUpdatesFromElement(element: Element): SManga = popularMangaFromElement(element)
    override fun latestUpdatesNextPageSelector(): String? = popularMangaNextPageSelector()

    // 3. Search Galleries
    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = "$baseUrl/gallery.php".toHttpUrl().newBuilder()
            .addQueryParameter("search", query)
            .addQueryParameter("page", (page - 1).toString())
            .build()
        return GET(url, headers)
    }

    override fun searchMangaSelector(): String = popularMangaSelector()
    override fun searchMangaFromElement(element: Element): SManga = popularMangaFromElement(element)
    override fun searchMangaNextPageSelector(): String? = popularMangaNextPageSelector()

    // 4. Gallery Details
    override fun mangaDetailsParse(document: Document): SManga = SManga.create().apply {
        title = document.selectFirst("title")?.text()?.substringBefore(" Porn Pics")?.trim() ?: "Gallery"
        author = document.selectFirst("a[href*=/profile.php]")?.text()
        description = document.selectFirst("span#cnt_description")?.text()
        genre = document.select("a.tags").joinToString { it.text() }
        status = SManga.COMPLETED
    }

    // 5. Single-Chapter Mapping
    override fun chapterListParse(response: okhttp3.Response): List<SChapter> {
        val chapter = SChapter.create().apply {
            name = "Gallery"
            setUrlWithoutDomain(response.request.url.encodedPath + "?view=2")
            chapter_number = 1f
        }
        return listOf(chapter)
    }

    override fun chapterListSelector(): String = throw UnsupportedOperationException()
    override fun chapterFromElement(element: Element): SChapter = throw UnsupportedOperationException()

    // 6. Image Pages
    override fun pageListParse(document: Document): List<Page> {
        return document.select("div#gallery img[src*=/images/thumb/]").mapIndexed { index, img ->
            val fullUrl = img.attr("abs:src").replace("/thumb/", "/full/")
            Page(index, imageUrl = fullUrl)
        }
    }

    override fun imageUrlParse(document: Document): String =
        document.selectFirst("img#mainPhoto")?.attr("abs:src") ?: ""
}
