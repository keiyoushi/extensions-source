package eu.kanade.tachiyomi.extension.en.patchfriday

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
import kotlin.time.Clock

@Source
abstract class PatchFriday : KeiSource() {

    override val supportsLatest = false
    private fun createManga(): SManga = SManga.create().apply {
        initialized = true
        title = "Patch Friday"
        status = SManga.Status.ONGOING
        url = ""
        author = "Patch Friday"
        artist = author
        thumbnailUrl = "https://patchfriday.com/patches/68.png"
        description = "The IT security webcomic"
    }

    // Popular

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(listOf(createManga()), false)

    // Latest

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    // Search

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = MangasPage(emptyList(), false)

    // Details + Chapters

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) createManga() else manga },
        chapters = { if (fetchChapters) fetchChapterList() else chapters },
    )

    private suspend fun fetchChapterList(): List<SChapter> {
        val chapters = mutableListOf<SChapter>()
        var document = client.get("$baseUrl/search/?search=", Fetch.DOCUMENT).asJsoup()
        var page = document.select("div > div:first-of-type > div:first-of-type > a").attr("abs:href").replace(baseUrl, "").replace("/", "").trim().toInt()
        while (page > 0) {
            val element = document.select("div > div > div:first-of-type > a")
            element.forEach {
                val chapter = SChapter.create()
                chapter.url = it.attr("abs:href").replace(baseUrl, "").trim()
                chapter.chapterNumber = chapter.url.replace("/", "").trim().toFloat()
                chapter.name = "#${chapter.chapterNumber.toInt()} - ${it.text()}"
                chapter.dateUpload = Clock.System.now().toEpochMilliseconds()
                chapters.add(chapter)
            }
            page -= 10
            document = client.get("$baseUrl/search/?search=&id=$page", Fetch.DOCUMENT).asJsoup()
        }
        // Add First Chapter becouse for some reason it does not show up in chapter search
        chapters.add(
            SChapter.create().apply {
                url = "/1/"
                chapterNumber = url.replace("/", "").trim().toFloat()
                name = "#${chapterNumber.toInt()} - The One"
                dateUpload = Clock.System.now().toEpochMilliseconds()
            },
        )
        return chapters
    }

    // Pages

    override suspend fun getPageList(chapter: SChapter): List<Page> = listOf(Page(0, baseUrl + chapter.url))

    override suspend fun getImageUrl(page: Page): String = client.get(page.url, Fetch.DOCUMENT).asJsoup().select("div#strip_image img").attr("abs:src")
}
