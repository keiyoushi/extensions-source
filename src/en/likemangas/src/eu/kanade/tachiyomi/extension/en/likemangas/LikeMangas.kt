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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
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
        val status = filters.firstInstanceOrNull<StatusFilter>()?.toUriPart()?.takeUnless { it == "all" }
        val sort = filters.firstInstanceOrNull<SortFilter>()?.toUriPart() ?: "lastest-chap"
        return parseFilteredManga(client.get(listUrl(page, sort, keyword, status), Fetch.DOCUMENT).asJsoup())
    }

    // The hot listing ignores the status filter, so a chosen status forces the search endpoint.
    private fun listUrl(page: Int, sort: String, keyword: String? = null, status: String? = null): HttpUrl {
        val builder = if (keyword == null && status == null) {
            "$baseUrl/hot".toHttpUrl().newBuilder()
        } else {
            "$baseUrl/search".toHttpUrl().newBuilder()
                .apply { keyword?.let { addQueryParameter("keyword", it) } }
                .apply { status?.let { addQueryParameter("status", it) } }
        }
        return builder
            .addQueryParameter("sortby", sort)
            .addQueryParameter("page", page.toString())
            .build()
    }

    override fun mangaUrl(url: HttpUrl): String? {
        if (url.pathSegments.firstOrNull() != "comic") return null
        return url.pathSegments.getOrNull(1)?.ifBlank { null }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/comic/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseMangaDetails(document).apply { url = manga.url }) {
            if (fetchChapters) fetchAllChapters(document) else chapters
        }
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
                client.get(url, Fetch.XHR).parseAs<Dto>().listChap,
                baseUrl,
            ).select("li.wp-manga-chapter")
            if (rows.isEmpty()) break
            rows.mapTo(chapters, ::chapterFromElement)
            if (rows.size < CHAPTERS_PER_PAGE) break
            pageNum++
        }
        return chapters.ifEmpty { parseChapterList(document) }
    }

    override fun chapterUrl(url: HttpUrl): String = url.pathSegments.last()

    override fun chapterMemo(url: HttpUrl): JsonObject = buildJsonObject { put("series", url.pathSegments[1]) }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/comic/${chapter.memo.getString("series")}/${chapter.url}"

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
