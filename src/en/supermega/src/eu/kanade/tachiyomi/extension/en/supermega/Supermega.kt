package eu.kanade.tachiyomi.extension.en.supermega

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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Source
abstract class Supermega : KeiSource() {

    override val supportsLatest = false
    private fun createManga(): SManga = SManga.create().apply {
        setUrlWithoutDomain("/")
        title = "SUPER MEGA"
        artist = "JohnnySmash"
        author = "JohnnySmash"
        status = SManga.Status.ONGOING
        description = ""
        thumbnailUrl = "https://www.supermegacomics.com/runningman.png"
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(listOf(createManga()), false)

    override suspend fun getLatestMangaList(page: Int) = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = MangasPage(listOf(createManga()), false)

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val manga = createManga()
        val chapters = if (fetchChapters) {
            val document = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
            val latestComicNumber = document.selectFirst("[name='bigbuttonprevious']")
                ?.parent()?.attr("abs:href")?.toHttpUrlOrNull()?.queryParameter("i")?.toIntOrNull()?.plus(1) ?: 0

            (1..latestComicNumber).reversed().map {
                SChapter.create().apply {
                    name = it.toString()
                    chapterNumber = it.toFloat()
                    setUrlWithoutDomain("?i=$it")
                }
            }
        } else {
            chapters
        }

        return SMangaUpdate(manga, chapters)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(baseUrl + chapter.url, Fetch.DOCUMENT).asJsoup()
        .select("img[border='4']").mapIndexed { i, element ->
            Page(i, imageUrl = element.absUrl("src"))
        }
}
