package eu.kanade.tachiyomi.extension.id.storyaboutus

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
import keiyoushi.utils.firstInstance
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import kotlin.time.Duration.Companion.minutes

@Source
abstract class StoryAboutUs : KeiSource() {
    override val supportsLatest: Boolean get() = false

    private val cdnUrl get() = "https://cdn.${baseUrl.toHttpUrl().host}"

    private val pdfClient by lazy {
        client.newBuilder()
            .connectTimeout(1.minutes)
            .readTimeout(3.minutes)
            .build()
    }

    private val pdfReader = PdfReader("storyaboutus_pdf") { url -> pdfClient.get(url, Fetch.XHR, NO_STORE) }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(pdfReader)

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(StatusFilter()))

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val status = filters.firstInstance<StatusFilter>().toUriPart()
        val mangas = client.get("$baseUrl/api/manga", Fetch.XHR).parseAs<List<MangaDto>>()
            .filter { it.title.contains(query.trim(), ignoreCase = true) }
            .filter { status.isEmpty() || it.status == status }
            .map { it.toSManga() }
        return MangasPage(mangas, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val id = url.queryParameter("title") ?: return null
        return fetchManga(id).takeIf { it.chapters.isNotEmpty() }?.toSManga()?.apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/chapter.html?title=${manga.url}"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/chapter.html?title=${chapter.url.substringAfter('/').substringBefore('/')}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val dto = fetchManga(manga.url)
        return SMangaUpdate(dto.toSManga(), dto.chapters.sortedByDescending { it.number }.map { it.toSChapter() })
    }

    private suspend fun fetchManga(id: String) = client.get("$baseUrl/api/manga/$id", Fetch.XHR).parseAs<MangaDto>()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val fileUrl = "$cdnUrl/${chapter.url}".toHttpUrl()
        return pdfReader.getPageList(fileUrl)
    }

    override suspend fun getImageUrl(page: Page): String = pdfReader.getImageUrl(page)

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(StatusFilter())

    private companion object {
        val NO_STORE = CacheControl.Builder().noStore().build()
    }
}
