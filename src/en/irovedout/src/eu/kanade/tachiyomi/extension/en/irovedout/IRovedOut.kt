package eu.kanade.tachiyomi.extension.en.irovedout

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
import keiyoushi.utils.tryParseDate
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class IRovedOut : KeiSource() {

    override val supportsLatest = false
    private val archiveUrl get() = "$baseUrl/archive"
    private val coverUrl = "https://i.ibb.co/2g7Htwq/irovedout.png"
    private val seriesTitle = "I Roved Out in Search of Truth and Love"
    private val authorName = "Alexis Flower"
    private val seriesGenre = "Fantasy"
    private val seriesDescription = """
        I ROVED OUT IN SEARCH OF TRUTH AND LOVE is written & illustrated by Alexis Flower.
        It updates in chunks anywhere between 3 and 30 pages long at least once a month.
    """.trimIndent()
    private val titleRegex = Regex("Book (\\d+): (.+)")

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        if (!fetchChapters) return SMangaUpdate(manga, chapters)

        val mainPage = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        val books = mainPage.select("#menu-menu > li > a[href^=$archiveUrl]")

        var chapterCounter = 1F
        val chaptersByBook = books.mapIndexed { bookIndex, book ->
            val bookNumber = bookIndex + 1
            val bookUrl = book.attr("href")
            val bookPage = client.get(bookUrl, Fetch.DOCUMENT).asJsoup()
            val chapterWraps = bookPage.select(".comic-archive-chapter-wrap")
            chapterWraps.map {
                val chapterWrap = it.selectFirst(".comic-archive-chapter-wrap")!!
                SChapter.create().apply {
                    name = "Book $bookNumber: ${chapterWrap.selectFirst(".comic-archive-chapter")!!.text()}"
                    url = chapterWrap.selectFirst(".comic-archive-title > a")!!.attr("href")
                    dateUpload = dateFormat.tryParseDate(chapterWrap.select(".comic-archive-date").last()!!.text())
                    chapterNumber = chapterCounter++
                }
            }
        }
        return SMangaUpdate(manga, chaptersByBook.flatten().reversed())
    }

    override suspend fun getImageUrl(page: Page): String {
        val comicPage = client.get(page.url, Fetch.DOCUMENT).asJsoup()
        return comicPage.selectFirst("#comic img")!!.attr("src")
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val match = titleRegex.matchEntire(chapter.name) ?: return listOf()
        val bookNumber = match.groups[1]!!.value.toInt()
        val title = match.groups[2]!!.value
        val bookPage = client.get(archiveUrl + if (bookNumber != 1) "-book-$bookNumber" else "", Fetch.DOCUMENT).asJsoup()
        val chapterWrap = bookPage.select(".comic-archive-chapter-wrap").find { it.selectFirst(".comic-archive-chapter")!!.text() == title }
        val pageUrls = chapterWrap?.select(".comic-archive-list-wrap .comic-archive-title > a")?.map { it.attr("href") } ?: return listOf()
        return pageUrls.mapIndexed { pageIndex, pageUrl ->
            Page(pageIndex, pageUrl)
        }
    }

    private fun createManga() = SManga.create().apply {
        url = "/"
        thumbnailUrl = coverUrl
        title = seriesTitle
        author = authorName
        artist = authorName
        description = seriesDescription
        genres = listOf(seriesGenre)
        status = SManga.Status.ONGOING
        initialized = true
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(listOf(createManga()), false)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = MangasPage(listOf(createManga()).filter { it.title.contains(query, ignoreCase = true) }, false)

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? = createManga().takeIf { url.host == baseUrl.toHttpUrl().host }
}

private val dateFormat = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
