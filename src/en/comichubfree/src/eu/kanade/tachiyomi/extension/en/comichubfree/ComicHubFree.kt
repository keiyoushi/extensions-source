package eu.kanade.tachiyomi.extension.en.comichubfree

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.textOrNull
import keiyoushi.utils.tryParseDate
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class ComicHubFree : KeiSource() {
    private val dateFormat = DateTimeFormatter.ofPattern("d-MMM-yyyy", Locale.ENGLISH)

    override suspend fun getPopularMangaList(page: Int) = parsePopular(
        client.get("$baseUrl/popular-comic?page=$page", Fetch.DOCUMENT).asJsoup(),
    )

    private fun parsePopular(document: Document): MangasPage {
        val mangas = document.select(".movie-list-index > .cartoon-box:has(.detail)").map { element ->
            SManga.create().apply {
                setUrlWithoutDomain(element.selectFirst("a")!!.absUrl("href"))
                title = element.selectFirst("h3")!!.text()
                thumbnailUrl = element.selectFirst("img")?.imageAttr()
            }
        }

        val hasNextPage = document.selectFirst("ul.pagination a[rel=next]:not(hidden)") != null

        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getLatestMangaList(page: Int) = parsePopular(
        client.get("$baseUrl/new-comic?page=$page", Fetch.DOCUMENT).asJsoup(),
    )

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/search-comic".toHttpUrl().newBuilder().apply {
            addQueryParameter("key", query)
            addQueryParameter("page", page.toString())
        }.build()
        return parsePopular(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val doc = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseDetails(doc), if (fetchChapters) parseChapters(doc) else chapters)
    }

    private fun parseDetails(document: Document): SManga {
        val hero = document.selectFirst("section.m-hero") ?: return SManga.create()

        val authorElement = hero.selectFirst("dl.m-meta dt:matchesOwn(^Author) + dd")
        val statusElement = hero.selectFirst("a.m-status")
        val genreElements = hero.select("ul.m-chips a.m-chip")

        val image = hero.selectFirst(".m-hero__cover img")

        return SManga.create().apply {
            description = document.selectFirst("#film-content")?.text()
            thumbnailUrl = image?.imageAttr()
            author = authorElement?.textOrNull()
            genres = genreElements.map { it.text() }
            status = parseStatus(statusElement?.text().orEmpty())
        }
    }

    private suspend fun parseChapters(document: Document): List<SChapter> {
        val chapters = mutableListOf<SChapter>()

        var document = document

        while (true) {
            document.select("section.episode-list a.m-chapters__link").mapTo(chapters) { urlElement ->
                val dateElement = urlElement.selectFirst("time.m-chapters__date")

                SChapter.create().apply {
                    setUrlWithoutDomain(urlElement.attr("abs:href"))
                    name = urlElement.selectFirst("span.m-chapters__title")?.text() ?: urlElement.text()
                    dateUpload = dateFormat.tryParseDate(dateElement?.text().orEmpty())
                }
            }

            val nextUrl = document.selectFirst("ul.pagination a[rel=next]:not(hidden)")?.absUrl("href")
            if (nextUrl.isNullOrEmpty()) {
                break
            }
            document = client.get(nextUrl, Fetch.DOCUMENT).asJsoup()
        }

        return chapters
    }

    override suspend fun getPageList(chapter: SChapter) = client.get("$baseUrl${chapter.url}/all", Fetch.DOCUMENT).asJsoup()
        .select("img.chapter_img").mapIndexed { index, element ->
            Page(index, imageUrl = element.imageAttr())
        }.distinctBy { it.imageUrl }

    private fun parseStatus(status: String): SManga.Status = when (status) {
        "Ongoing" -> SManga.Status.ONGOING
        "Completed" -> SManga.Status.COMPLETED
        else -> SManga.Status.UNKNOWN
    }

    private fun Element.imageAttr(): String = when {
        hasAttr("data-src") -> absUrl("data-src")
        else -> absUrl("src")
    }
}
