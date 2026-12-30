package eu.kanade.tachiyomi.extension.pl.boliblog

import eu.kanade.tachiyomi.network.HttpException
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
import keiyoushi.utils.tryParseZonedDateTime
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.format.DateTimeFormatter

private val IMAGE_EXTENSIONS = listOf(".jpg", ".jpeg", ".png", ".gif", ".bmp", ".webp")

@Source
abstract class BoliBlog : KeiSource() {
    override val supportsLatest = false

    private val zonedDateTimeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX")

    private val mangaEntry = SManga(
        url = "",
        title = "Boli Blog - Blog o cycuszkach",
        thumbnailUrl = "https://2.bp.blogspot.com/-3CAtxKVS5SQ/U-luSVUbLkI/AAAAAAAAA0s/QQUn74smth0/s1600/apples.png",
        author = "AU",
        status = SManga.Status.ONGOING,
        description = "Blog o cycuszkach",
        initialized = true,
    )

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(listOf(mangaEntry), hasNextPage = false)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val result = if (mangaEntry.title.contains(query, true)) listOf(mangaEntry) else emptyList()
        return MangasPage(result, false)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        if (!fetchChapters) return SMangaUpdate(manga, chapters)

        val latestChapterUrl = chapters.firstOrNull()?.url
        val newChapters = mutableListOf<SChapter>()

        var page = 1

        while (true) {
            val pageChapters = getChaptersPage(page)

            if (pageChapters.isEmpty()) break

            val newPageChapters = pageChapters.takeWhile {
                it.url != latestChapterUrl
            }

            newChapters.addAll(newPageChapters)

            if (newPageChapters.size < pageChapters.size) break

            page++
        }

        newChapters.forEachIndexed { index, chapter ->
            chapter.chapterNumber = (chapters.size + newChapters.size - index).toFloat()
        }

        return SMangaUpdate(
            manga = manga,
            chapters = (newChapters + chapters),
        )
    }

    private suspend fun getChaptersPage(page: Int): List<SChapter> {
        val response = client.get("$baseUrl/page/$page/", Fetch.DOCUMENT, ensureSuccess = false)
        if (response.code == 404) {
            response.close()
            return emptyList()
        }
        if (!response.isSuccessful) {
            val code = response.code
            response.close()
            throw HttpException(code)
        }
        val doc = response.asJsoup()

        return doc.select("article:has(img)").mapNotNull { article ->
            val title = article.selectFirst(".entry-title a")!!
            val url = title.absUrl("href").toHttpUrl()

            SChapter(
                url = url.encodedPath,
                name = title.text(),
                dateUpload = article.selectFirst("time")
                    ?.attr("datetime")
                    .let(zonedDateTimeFormat::tryParseZonedDateTime),
            )
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(baseUrl + chapter.url, Fetch.DOCUMENT).asJsoup()
        val pages = mutableListOf<Page>()

        val images = document.select("div.entry-content img")
        var pageNumber = 1

        images.forEachIndexed { _, img ->
            val src = img.absUrl("src")

            // exclude dead links
            if (!src.contains("imageshack.us")) {
                pages.add(Page(index = pageNumber++, imageUrl = src))
            }

            // Check if the image is wrapped inside an <a> tag
            // Author sometimes adds "Easter Eggs" where image is a hyperlink to next panel
            val parentLink = img.closest("a")

            if (parentLink != null) {
                val linkHref = parentLink.absUrl("href")

                if (linkHref.isNotEmpty() && IMAGE_EXTENSIONS.any { linkHref.contains(it, ignoreCase = true) } && !linkHref.contains("imageshack.us")) {
                    pages.add(Page(index = pageNumber++, imageUrl = linkHref))
                }
            }
        }

        return pages
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()
}
