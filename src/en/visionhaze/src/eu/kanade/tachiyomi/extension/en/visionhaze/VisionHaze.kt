package eu.kanade.tachiyomi.extension.en.visionhaze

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
import java.lang.UnsupportedOperationException

@Source
abstract class VisionHaze : KeiSource() {
    private fun manga(): SManga = SManga.create().apply {
        title = "Vision Haze"
        thumbnailUrl = "$baseUrl/_assets/media/banners/banner0.png"
        author = "Yttrium"
        status = SManga.Status.UNKNOWN
        url = "/"
        initialized = true
    }

    override val supportsLatest: Boolean = false
    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(
        mangas = listOf(manga()),
        hasNextPage = false,
    )

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = MangasPage(
        mangas = listOf(manga()),
        hasNextPage = false,
    )

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        if (!fetchChapters) {
            return SMangaUpdate(manga, chapters)
        }

        val document = client.get("$baseUrl/archive/", Fetch.DOCUMENT).asJsoup()
        val chapterTitles = document.select(".archive").map {
            it.select("b").text()
        }
        val chapterPayload = document.select(".archivepayload")

        val chapters = mutableListOf<SChapter>()
        chapterTitles.zip(chapterPayload).forEach { (cTitle, payload) ->
            payload.select("a").forEach {
                val url = it.absUrl("href")
                val pageNum = it.text()
                val title = "Page $pageNum - $cTitle"
                chapters.add(
                    SChapter.create().apply {
                        setUrlWithoutDomain(url)
                        name = title
                    },
                )
            }
        }

        return SMangaUpdate(
            manga = manga,
            chapters = chapters.reversed(),
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val pageNum = chapter.url.substringAfterLast("?p=").toIntOrNull() ?: return emptyList()
        val pageNumFormatted = pageNum.toString().padStart(3, '0')
        return listOf(Page(0, imageUrl = "$baseUrl/comic/p$pageNumFormatted.png"))
    }
}
