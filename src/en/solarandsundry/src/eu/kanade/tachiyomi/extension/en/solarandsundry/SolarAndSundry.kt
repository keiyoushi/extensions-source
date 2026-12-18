package eu.kanade.tachiyomi.extension.en.solarandsundry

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

private const val ARCHIVE_URL = "https://sas.ewanb.me"

@Source
abstract class SolarAndSundry : KeiSource() {

    override val supportsLatest = false

    @Serializable
    private class SasPage(
        @SerialName("page_number") val pageNumber: Int,
        @SerialName("image_url") val imageUrl: String,
        val name: String,
        @SerialName("published_at") val publishedAt: String,
    )

    private fun createManga(): SManga = SManga.create().apply {
        title = "Solar and Sundry"
        url = "/page"
        author = "Ewan Breakey"
        artist = author
        status = SManga.Status.ONGOING
        description = "a sci-fi horror webcomic about life blooming against all odds"
        thumbnailUrl = "https://imagedelivery.net/zthi1l8fKrUGB5ig08mq-Q/de292ba7-f164-4f43-ec17-1876a7a44600/public"
    }

    // Popular

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(listOf(createManga()), false)

    // Latest

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    // Search

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = MangasPage(emptyList(), false)

    // Details & Chapters

    override fun getMangaUrl(manga: SManga): String = ARCHIVE_URL

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val details = if (fetchDetails) createManga() else manga
        if (!fetchChapters) return SMangaUpdate(details, chapters)

        val pages = client.get(baseUrl + manga.url, Fetch.XHR).parseAs<List<SasPage>>()
        val chapterList = pages.map { page ->
            SChapter.create().apply {
                name = page.name
                setUrlWithoutDomain(baseUrl + "/page/" + page.pageNumber)
                chapterNumber = page.pageNumber.toFloat()
                dateUpload = Instant.tryParse(page.publishedAt)
            }
        }.reversed()

        return SMangaUpdate(details, chapterList)
    }

    override fun getChapterUrl(chapter: SChapter): String = ARCHIVE_URL + "/comic/" + chapter.chapterNumber

    // Pages

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val page = client.get(baseUrl + chapter.url, Fetch.XHR).parseAs<SasPage>()

        return listOf(Page(0, "", page.imageUrl))
    }
}
