package eu.kanade.tachiyomi.extension.en.hentaikisu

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
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.io.encoding.Base64

@Source
abstract class HentaiKisu : KeiSource() {
    override val supportsLatest = false

    // ============================== Popular ==============================
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val mangas = client.get("$baseUrl/backend/infinite.index.php?p=$page", Fetch.XHR)
            .parseAs<List<Dto>>()
            .map { it.toSManga() }
        return MangasPage(mangas, mangas.isNotEmpty())
    }

    // ============================== Latest ===============================
    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    // ============================== Search ===============================
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/search".toHttpUrl().newBuilder()
            .addQueryParameter("s", query)
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val elements = document.select("div.book-list a")

        val mangas = elements.mapNotNull { element ->
            runCatching {
                SManga.create().apply {
                    setUrlWithoutDomain(element.absUrl("href"))
                    title = element.selectFirst("div.book-description p")!!.text()
                    thumbnailUrl = element.selectFirst("img.lozad")?.attr("abs:data-src")
                }
            }.getOrNull()
        }

        return MangasPage(mangas, false)
    }

    // ============================== Details ==============================
    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val response = client.get(getMangaUrl(manga), Fetch.DOCUMENT)
        val chapterUrl = response.request.url.encodedPath
        val document = response.asJsoup()

        val details = SManga.create().apply {
            title = document.selectFirst("div#info h1")!!.text()
            thumbnailUrl = document.selectFirst("div#cover img")?.attr("abs:src")
            artist = document.selectFirst("div.tag-container:contains(Artist:) span.tags")?.text()
            genres = document.select("div.tag-container:contains(Categories:) span.tags a.tag")
                .map { it.ownText() }
            author = document.selectFirst("div.tag-container:contains(Group:) span.tags")?.text()
            status = SManga.Status.COMPLETED
            updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE
        }

        val chapterList = listOf(
            SChapter.create().apply {
                url = chapterUrl
                name = "Chapter"
                dateUpload = 0L
            },
        )

        return SMangaUpdate(details, chapterList)
    }

    // =============================== Pages ===============================
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val readUrl = chapter.url.replace("/g/", "/read/")
        val document = client.get(baseUrl + readUrl, Fetch.DOCUMENT).asJsoup()
        val scriptContent = document.selectFirst("script:containsData(la =)")?.data()
            ?: throw Exception("Could not find page data")

        val base64Data = LA_REGEX.find(scriptContent)?.groupValues?.get(1)
            ?: throw Exception("Could not extract base64 data")

        val decodedString = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(base64Data).decodeToString()

        return decodedString.split(",").mapIndexed { index, url ->
            Page(index, imageUrl = url)
        }
    }

    companion object {
        private val LA_REGEX = Regex("""la\s*=\s*'([A-Za-z0-9+/=]+)'""")
    }
}
