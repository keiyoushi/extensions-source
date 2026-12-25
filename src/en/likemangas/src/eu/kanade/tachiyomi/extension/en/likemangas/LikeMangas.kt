package eu.kanade.tachiyomi.extension.en.likemangas

import eu.kanade.tachiyomi.multisrc.hentaireadio.HentaiReadio
import eu.kanade.tachiyomi.multisrc.hentaireadio.SortFilter
import eu.kanade.tachiyomi.multisrc.hentaireadio.StatusFilter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

@Source
abstract class LikeMangas : HentaiReadio() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = parseFilteredManga(client.get(listUrl(page, "top-manga"), Fetch.DOCUMENT).asJsoup())

    override suspend fun getLatestMangaList(page: Int): MangasPage = parseFilteredManga(client.get(listUrl(page, "lastest-chap"), Fetch.DOCUMENT).asJsoup())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val keyword = query.ifBlank { null }
        // Status is only honoured on the search endpoint.
        val status = keyword?.let { filters.firstInstanceOrNull<StatusFilter>()?.toUriPart()?.takeUnless { it == "all" } }
        val sort = filters.firstInstanceOrNull<SortFilter>()?.toUriPart() ?: "lastest-chap"
        return parseFilteredManga(client.get(listUrl(page, sort, keyword, status), Fetch.DOCUMENT).asJsoup())
    }

    private fun listUrl(page: Int, sort: String, keyword: String? = null, status: String? = null): HttpUrl {
        val builder = if (keyword == null) {
            "$baseUrl/hot".toHttpUrl().newBuilder()
        } else {
            "$baseUrl/search".toHttpUrl().newBuilder().addQueryParameter("keyword", keyword)
        }
        return builder
            .addQueryParameter("sortby", sort)
            .apply { status?.let { addQueryParameter("status", it) } }
            .addQueryParameter("page", page.toString())
            .build()
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga {
        if (
            url.host != baseUrl.toHttpUrl().host ||
            url.pathSegments.getOrNull(0) != "comic" ||
            url.pathSegments.getOrNull(1).isNullOrBlank() ||
            !url.pathSegments.getOrNull(2).isNullOrBlank()
        ) {
            throw Exception("Unsupported URL")
        }

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return parseMangaDetails(document).apply {
            this.url = getUrlWithoutDomain(url.toString())
            initialized = true
        }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseMangaDetails(document).apply { url = manga.url }) { fetchAllChapters(document) }
    }

    // The series page only embeds the newest chapters; older ones are paged in over this endpoint.
    private suspend fun fetchAllChapters(document: Document): List<SChapter> {
        val mangaId = document.selectFirst("#title-detail-manga")?.attr("data-manga")
            ?.ifBlank { null }
            ?: return parseChapterList(document)

        val chapters = mutableListOf<SChapter>()
        var pageNum = 1
        while (true) {
            val url = "$baseUrl/ajax/load_list_chapter".toHttpUrl().newBuilder()
                .addQueryParameter("manga_id", mangaId)
                .addQueryParameter("page_num", pageNum.toString())
                .build()
            val rows = Jsoup.parseBodyFragment(
                client.get(url, Fetch.XHR).parseAs<ChapterListDto>().listChap,
            ).select("li.wp-manga-chapter")
            if (rows.isEmpty()) break
            rows.mapTo(chapters, ::chapterFromElement)
            if (rows.size < CHAPTERS_PER_PAGE) break
            pageNum++
        }
        return chapters.ifEmpty { parseChapterList(document) }
    }

    // The image CDN rejects requests that carry the site referer.
    override fun getImageRequest(page: Page): Request = super.getImageRequest(page).newBuilder()
        .removeHeader("Referer")
        .build()

    override fun getFilterList(data: JsonElement?) = FilterList(
        StatusFilter(),
        SortFilter(),
    )

    companion object {
        private const val CHAPTERS_PER_PAGE = 50
    }
}
