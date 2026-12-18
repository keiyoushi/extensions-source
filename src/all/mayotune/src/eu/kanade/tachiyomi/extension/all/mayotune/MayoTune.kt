package eu.kanade.tachiyomi.extension.all.mayotune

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
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class MayoTune : KeiSource() {

    private val chapterEndpoint: String get() = if (lang == "ja") "raw" else ""

    private val names = mapOf(
        "en" to "Tune In to the Midnight Heart",
        "ja" to "真夜中ハートチューン",
        "all" to "Mayonaka Heart Tune",
    )

    private val source = SManga.create().apply {
        title = names[lang] ?: names["all"]!!
        url = "/"
        thumbnailUrl = "$baseUrl/img/cover.jpg"
        author = "Masakuni Igarashi"
    }

    // Popular
    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(listOf(source), false)

    // Latest
    override suspend fun getLatestMangaList(page: Int): MangasPage = MangasPage(listOf(source), false)

    // Search
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val mangas = mutableListOf<SManga>()

        if (names.any { it.value.lowercase().contains(query.lowercase()) } ||
            source.author?.lowercase()?.contains(query.lowercase()) == true
        ) {
            mangas.add(source)
        }

        return MangasPage(mangas, false)
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val id = (baseUrl + chapter.url).toHttpUrl().queryParameter("id")
        return "$baseUrl/$chapterEndpoint/chapter/$id"
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) fetchDetails() else manga },
        chapters = { if (fetchChapters) fetchChapterList() else chapters },
    )

    // Details
    private suspend fun fetchDetails(): SManga {
        val document = client.get(baseUrl + source.url, Fetch.DOCUMENT).asJsoup()
        val statusText =
            document.selectFirst("div.text-center:contains(Status)")?.text()
                ?.substringBefore("Status")
                ?.trim()

        return SManga.create().apply {
            url = source.url
            title = source.title
            artist = source.artist
            author = source.author
            description = document.selectFirst(".text-lg")?.text()
            genres = document.selectFirst("span.text-sm:nth-child(2)")?.text()
                ?.split("•")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
            status = when (statusText) {
                "Ongoing" -> SManga.Status.ONGOING
                "Completed" -> SManga.Status.COMPLETED
                "Cancelled" -> SManga.Status.CANCELLED
                "Hiatus" -> SManga.Status.ON_HIATUS
                "Finished" -> SManga.Status.PUBLISHING_FINISHED
                else -> SManga.Status.UNKNOWN
            }
            thumbnailUrl = document.selectFirst("img.object-contain")?.absUrl("src")
                ?.ifEmpty { source.thumbnailUrl }
        }
    }

    // Chapters
    private suspend fun fetchChapterList(): List<SChapter> {
        val chapters = client.get("$baseUrl/api/$chapterEndpoint/chapters", Fetch.XHR).parseAs<List<ChapterDto>>()
        return chapters.sortedByDescending { it.number }.map { chapter ->
            SChapter.create().apply {
                url = chapter.getChapterURL(chapterEndpoint)
                name = chapter.getChapterTitle()
                chapterNumber = chapter.number
                dateUpload = chapter.getDateTimestamp()
            }
        }
    }

    // Pages
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterDto = client.get(baseUrl + chapter.url, Fetch.XHR).parseAs<ChapterDto>()
        return List(chapterDto.pageCount) { index ->
            Page(index, imageUrl = "$baseUrl/api/manga/${chapterDto.id}/${index + 1}")
        }
    }
}
