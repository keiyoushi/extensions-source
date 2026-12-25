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
import keiyoushi.utils.parseAs
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

@Source
abstract class LikeMangas : HentaiReadio() {

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = "$baseUrl/hot".toHttpUrl().newBuilder()
            .addQueryParameter("sortby", "top-manga")
            .addQueryParameter("page", page.toString())
            .build()
        return parseFilteredManga(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = "$baseUrl/hot".toHttpUrl().newBuilder()
            .addQueryParameter("sortby", "lastest-chap")
            .addQueryParameter("page", page.toString())
            .build()
        return parseFilteredManga(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = if (query.isBlank()) {
            "$baseUrl/hot".toHttpUrl().newBuilder()
        } else {
            "$baseUrl/search".toHttpUrl().newBuilder()
                .addQueryParameter("keyword", query)
        }
        url.addQueryParameter("page", page.toString())

        filters.forEach { filter ->
            when (filter) {
                // Status is only honoured on the search endpoint.
                is StatusFilter -> if (query.isNotBlank()) {
                    filter.toUriPart().takeUnless { it == "all" }
                        ?.let { url.addQueryParameter("status", it) }
                }
                is SortFilter -> url.addQueryParameter("sortby", filter.toUriPart())
                else -> {}
            }
        }

        return parseFilteredManga(client.get(url.build(), Fetch.DOCUMENT).asJsoup())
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
            setUrlWithoutDomain(url.toString())
        }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(baseUrl + manga.url, Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseMangaDetails(document)) { fetchAllChapters(document) }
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

@Serializable
private class ChapterListDto(
    @SerialName("list_chap") val listChap: String = "",
)
