package eu.kanade.tachiyomi.extension.pt.pointzerotoons

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstance
import keiyoushi.utils.textOrNull
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document

@Source
abstract class PointZeroToons : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = rateLimit(3)

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", getFilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage = parseMangaList(client.get(mangaListUrl(page, "updated"), Fetch.DOCUMENT).asJsoup())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sort = sortFilterList[filters.firstInstance<SortFilter>().state].first
        val status = statusFilterList[filters.firstInstance<StatusFilter>().state].first
        val type = typeFilterList[filters.firstInstance<TypeFilter>().state].first
        val genre = genreFilterList[filters.firstInstance<GenreFilter>().state].first

        return parseMangaList(client.get(mangaListUrl(page, sort, query, status, type, genre), Fetch.DOCUMENT).asJsoup())
    }

    private fun mangaListUrl(
        page: Int,
        order: String,
        query: String = "",
        status: String = "",
        type: String = "",
        genre: String = "",
    ): String {
        val url = (if (page > 1) "$baseUrl/manga/page/$page/" else "$baseUrl/manga/").toHttpUrl().newBuilder()
        url.addQueryParameter("order", order)
        if (query.isNotEmpty()) url.addQueryParameter("s", query)
        if (status.isNotEmpty()) url.addQueryParameter("status", status)
        if (type.isNotEmpty()) url.addQueryParameter("type", type)
        if (genre.isNotEmpty()) url.addQueryParameter("genre", genre)
        return url.build().toString()
    }

    private fun parseMangaList(document: Document): MangasPage {
        val mangas = document.select("article.inkra-catalog-card")
            .map { card ->
                SManga.create().apply {
                    setUrlWithoutDomain(card.selectFirst("a.inkra-catalog-card__media")!!.absUrl("href"))
                    title = card.selectFirst("h3 a")!!.text()
                    thumbnailUrl = card.selectFirst("img")?.absUrl("src")
                }
            }
            .filterNot { it.title.contains(NOVEL_MARKER, ignoreCase = true) }
        return MangasPage(mangas, document.selectFirst("a.next.page-numbers") != null)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        val chapterList = document.select("article.inkra-chapter-item").map { item ->
            SChapter.create().apply {
                setUrlWithoutDomain(item.selectFirst("a.inkra-chapter-item__link")!!.absUrl("href"))
                name = item.selectFirst(".inkra-chapter-item__label")!!.text()
                chapterNumber = item.attr("data-number").toFloatOrNull() ?: -1f
            }
        }

        return SMangaUpdate(parseMangaDetails(document, manga), chapterList)
    }

    private fun parseMangaDetails(document: Document, manga: SManga): SManga {
        val details = document.select("dl.inkra-series-detail-list")
        fun detail(label: String): String? = details.select("dt:contains($label)").firstOrNull()
            ?.nextElementSibling()
            ?.textOrNull()

        return manga.apply {
            title = document.selectFirst("h1.inkra-page-title")!!.text()
            thumbnailUrl = document.selectFirst(".inkra-series-cover img")?.absUrl("src")
            description = document.selectFirst(".inkra-series-synopsis")?.textOrNull()
            author = detail("Autor")
            genres = listOfNotNull(detail("Tipo")?.replaceFirstChar { it.uppercase() })
            originalLanguage = when (detail("Tipo")?.lowercase()) {
                "manga" -> "ja"
                "manhwa" -> "ko"
                "manhua" -> "zh"
                else -> null
            }
            status = when (detail("Status")?.lowercase()) {
                "ongoing", "on-going" -> SManga.Status.ONGOING
                "completed" -> SManga.Status.COMPLETED
                "hiatus" -> SManga.Status.ON_HIATUS
                "canceled" -> SManga.Status.CANCELLED
                "dropped" -> SManga.Status.DROPPED
                else -> SManga.Status.UNKNOWN
            }
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("figure.inkra-reader-page img")
        .mapIndexed { index, img -> Page(index, imageUrl = img.absUrl("src")) }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        SortFilter(sortFilterList.map { it.second }.toTypedArray()),
        Filter.Separator(),
        StatusFilter(statusFilterList.map { it.second }.toTypedArray()),
        Filter.Separator(),
        TypeFilter(typeFilterList.map { it.second }.toTypedArray()),
        Filter.Separator(),
        GenreFilter(genreFilterList.map { it.second }.toTypedArray()),
    )
}

// Listing cards don't expose the type, so novels are only recognisable by the "(NOVEL)" marker the site puts in their titles.
private const val NOVEL_MARKER = "(NOVEL)"
