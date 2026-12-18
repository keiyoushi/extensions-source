package eu.kanade.tachiyomi.extension.en.explosm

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
import keiyoushi.utils.tryParseDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class Explosm : KeiSource() {

    override val supportsLatest = false

    private val archivePage get() = "$baseUrl/comics"

    private suspend fun getArchiveAllYears(): Map<String, Map<String, List<ComicDto>>> {
        val jsonPath = client.get(archivePage, Fetch.DOCUMENT).asJsoup()
            .select("head > script").last()?.attr("src")
            ?.replace("static", "data")
            ?.replaceAfterLast("/", "comics.json")
            ?: throw Exception("Error at last() in getArchiveAllYears")
        return client.get(baseUrl + jsonPath, Fetch.XHR).parseAs<ComicsResponse>().pageProps.comicArchiveData
    }

    // Popular

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val eachYearAsAManga = getArchiveAllYears().keys
            .map { year ->
                SManga.create().apply {
                    initialized = true
                    title = "C&H $year"
                    url = year
                    thumbnailUrl = "https://vhx.imgix.net/vitalyuncensored/assets/13ea3806-5ebf-4987-bcf1-82af2b689f77/S2E4_Still1.jpg"
                    author = "Explosm.net"
                }
            }
            .reversed()

        return MangasPage(eachYearAsAManga, false)
    }

    // Latest

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    // Search

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = MangasPage(emptyList(), false)

    // Details

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/comics#${manga.url}-01"

    // Chapters

    private val date = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        if (!fetchChapters) return SMangaUpdate(manga, chapters)

        var chapterCount = 0F
        val chapterList = getArchiveAllYears()[manga.url]
            ?.values
            ?.flatMap { month ->
                month.map { comic ->
                    chapterCount++
                    SChapter.create().apply {
                        name = comic.slug
                        // we get the url for page.imageurl here
                        val imageUrl = when {
                            comic.fileStatic != null -> comic.fileStatic
                            comic.file?.startsWith("http") == true -> comic.file
                            else -> "https://files.explosm.net/comics/${comic.file}"
                        }
                        url = "/comics/${comic.slug}#$imageUrl"
                        dateUpload = date.tryParseDateTime(comic.publishAt)
                        scanlators = listOfNotNull(comic.authorName)
                        chapterNumber = chapterCount // so no "missing chapters" warning in app
                    }
                }
            }
            ?.reversed()
            ?: throw Exception("Error with main jsonObject")

        return SMangaUpdate(manga, chapterList)
    }

    // Pages

    override suspend fun getPageList(chapter: SChapter): List<Page> = listOf(Page(0, "", chapter.url.substringAfter("#")))
}
