package eu.kanade.tachiyomi.extension.es.jabrascan

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.pdf.PdfReader
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.parseAs
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import kotlin.time.Clock

@Source
abstract class JabraScan : KeiSource() {

    private val imageUrl get() = "https://img.${baseUrl.toHttpUrl().host}"

    private val booksUrl get() = "https://books.${baseUrl.toHttpUrl().host}"

    private val pdfReader = PdfReader("jabrascan_pdf") { url -> client.get(url, Fetch.XHR, NO_STORE) }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(pdfReader)

    // The site lists its works by their latest chapter, and has no other order
    override val supportsLatest = false

    override suspend fun getPopularMangaList(page: Int) = MangasPage(getWorks().map { it.toSManga(imageUrl) }, false)

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val works = getWorks().filter { it.matches(query.trim()) }
        return MangasPage(works.map { it.toSManga(imageUrl) }, false)
    }

    private suspend fun getWorks() = client.get("$baseUrl/obras/carrousel", Fetch.XHR).parseAs<List<WorkDto>>()
        .filter { it.isVisible }
        .sortedByDescending { it.lastChapterDate }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val id = url.fragment?.substringBefore('/')?.takeIf { it.isNotEmpty() } ?: return null
        return getWorks().firstOrNull { it.id == id }?.toSManga(imageUrl)?.apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/#${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String {
        val (workId, number) = chapter.url.split('/', limit = 3)
        return "$baseUrl/#$workId/Chapter$number"
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) getWorks().first { it.id == manga.url }.toSManga(imageUrl) else manga },
        chapters = { if (fetchChapters) getChapters(manga.url) else chapters },
    )

    // Like the site: the chapters out by today, newest first, and the PDFs only, as the .txt chapters are text
    private suspend fun getChapters(workId: String): List<SChapter> {
        val path = client.get("$baseUrl/capitulos.json", Fetch.XHR).parseAs<Map<String, String>>()[workId]
            ?: return emptyList()
        val now = Clock.System.now().toEpochMilliseconds()
        return client.get("$baseUrl/$path", Fetch.XHR).parseAs<Map<String, List<ChapterDto>>>()[workId].orEmpty()
            .filter { it.isPdf && it.uploadDate <= now }
            .sortedWith(compareByDescending<ChapterDto> { it.uploadDate }.thenByDescending { it.number.toFloatOrNull() })
            .map { it.toSChapter(workId) }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (workId, number, file) = chapter.url.split('/', limit = 3)
        // As the site's reader: chapters past 999 are in a folder of their own, the work's id followed by the thousands
        val folder = workId + if ((number.toDoubleOrNull() ?: 0.0) > 999) number.dropLast(3) else ""
        val fileUrl = booksUrl.toHttpUrl().newBuilder().addPathSegment(folder).addPathSegment(file).build()
        return pdfReader.getPageList(fileUrl)
    }

    override suspend fun getImageUrl(page: Page): String = pdfReader.getImageUrl(page)

    private companion object {
        val NO_STORE = CacheControl.Builder().noStore().build()
    }
}
