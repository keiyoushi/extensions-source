package eu.kanade.tachiyomi.extension.en.mangabolt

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
import keiyoushi.utils.firstInstance
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import kotlin.time.Instant

@Source
abstract class MangaBolt : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(page, "", emptyList())

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(page, "", listOf("sort" to "updated"))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val params = buildList {
            filters.firstInstance<GenreFilter>().state.filter { it.state }.forEach { add("genre[]" to it.name) }
            add("status" to filters.firstInstance<StatusFilter>().value)
            add("type" to filters.firstInstance<TypeFilter>().value)
            add("sort" to filters.firstInstance<SortFilter>().value)
        }
        return getMangaList(page, query.trim(), params)
    }

    private suspend fun getMangaList(page: Int, query: String, params: List<Pair<String, String>>): MangasPage {
        val url = "$baseUrl/search".toHttpUrl().newBuilder().apply {
            if (query.isNotEmpty()) addQueryParameter("q", query)
            params.filter { it.second.isNotEmpty() }.forEach { addQueryParameter(it.first, it.second) }
            addQueryParameter("page", page.toString())
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("article.series-card h3 a").map { link ->
            SManga(
                url = link.attr("href"),
                title = link.text(),
                thumbnailUrl = link.closest("article")!!.selectFirst(".cover-link img")?.attr("abs:src"),
            )
        }
        return MangasPage(mangas, document.selectFirst(".pagination a[rel=next]") != null)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.size < 3 || url.pathSegments[0] != "series") return null
        val manga = SManga(url = url.encodedPath, title = "")
        return parseDetails(manga, client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get("${getMangaUrl(manga)}?chapters=all", Fetch.DOCUMENT).asJsoup()

        val chapterList = document.select("ol[data-full-chapters] li[data-chapter-entry] > a").map { link ->
            SChapter(
                url = link.attr("href"),
                name = link.select(".chapter-row-copy").text(),
                dateUpload = Instant.tryParse(link.selectFirst("time")?.attr("datetime")),
            )
        }

        return SMangaUpdate(parseDetails(manga, document), chapterList)
    }

    private fun parseDetails(manga: SManga, document: Document): SManga = manga.apply {
        val overview = document.selectFirst("section.series-overview")!!
        title = overview.selectFirst("h1")!!.text()
        thumbnailUrl = overview.selectFirst(".series-cover img")?.attr("abs:src")
        description = overview.selectFirst(".series-description")?.text()
        genre = overview.select(".genre-list a").joinToString { it.text() }
        status = when (overview.selectFirst(".series-facts dt:contains(Status) + dd")?.text()?.lowercase()) {
            "publishing", "ongoing" -> SManga.Status.ONGOING
            "finished" -> SManga.Status.COMPLETED
            "on hiatus" -> SManga.Status.ON_HIATUS
            "discontinued" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select("[data-reader-stage] [data-page-slot] img").mapIndexed { index, img ->
            Page(index, imageUrl = img.attr("abs:src"))
        }
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        SortFilter(),
        StatusFilter(),
        TypeFilter(),
        GenreFilter(),
    )
}
