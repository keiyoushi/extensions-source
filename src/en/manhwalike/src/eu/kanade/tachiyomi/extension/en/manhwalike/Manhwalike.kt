package eu.kanade.tachiyomi.extension.en.manhwalike

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Source
abstract class Manhwalike : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = rateLimit(2) { it.host == baseUrl.toHttpUrl().host }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList("$baseUrl/top-manga?page=$page")

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList("$baseUrl/?page=$page")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
        if (query.isNotEmpty()) {
            url.addPathSegment("search").addQueryParameter("q", query)
        } else {
            val genre = filters.firstInstanceOrNull<GenreFilter>()?.toUriPart().orEmpty()
            if (genre.isEmpty()) {
                url.addPathSegment("top-manga")
            } else {
                url.addPathSegment("manhwa-genre").addPathSegment(genre)
            }
        }
        url.addQueryParameter("page", page.toString())
        return getMangaList(url.build().toString())
    }

    private suspend fun getMangaList(url: String): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        // Page 1 of some lists also carries carousels of the same cards; only the main list paginates.
        val mangas = document.select(".mt-updates article.mt-update").map(::mangaFromElement)
        val hasNextPage = document.selectFirst(".mt-pager a[rel=next]") != null
        return MangasPage(mangas, hasNextPage)
    }

    private fun mangaFromElement(element: Element): SManga {
        val link = element.selectFirst(".mt-update__title a")!!
        return SManga(
            url = link.absUrl("href").toHttpUrl().encodedPath,
            title = link.text(),
            thumbnailUrl = element.selectFirst(".mt-update__cover img")?.absUrl("src"),
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "manhwa") return null
        val slug = url.pathSegments.getOrNull(1) ?: return null
        val manga = SManga(url = "/manhwa/$slug", title = "")
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return manga.apply {
            parseDetails(document)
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

        val chapterList = document.select("ol.mt-clist li a").map { element ->
            SChapter(
                url = element.absUrl("href").toHttpUrl().encodedPath,
                name = element.selectFirst(".mt-clist__name")!!.text(),
                dateUpload = dateFormat.tryParseDate(element.selectFirst("time")?.attr("datetime"), dateZone),
            )
        }

        return SMangaUpdate(manga.apply { parseDetails(document) }, chapterList)
    }

    private fun SManga.parseDetails(document: Document) {
        title = document.selectFirst("h1.mt-dhero__title")!!.text()
        author = document.selectFirst("p.mt-dhero__by")?.text()?.removePrefix("by")?.trim()?.ifEmpty { null }
        genre = document.select("ul.mt-dhero__genres a").joinToString { it.text() }
        thumbnailUrl = document.selectFirst("figure.mt-dhero__cover img")?.absUrl("src")
        status = when {
            document.selectFirst(".mt-dhero__tags .mt-kind--ongoing") != null -> SManga.Status.ONGOING
            document.selectFirst(".mt-dhero__tags .mt-kind--end") != null -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
        val altNames = document.selectFirst("p.mt-dhero__alt")?.text()
        description = listOfNotNull(
            document.selectFirst(".mt-synopsis .about")?.text(),
            altNames?.let { "Alternative names: $it" },
        ).joinToString("\n\n")
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val document = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()
        return document.select(".mt-pages figure.mt-page img, .mt-pages .page-chapter img").mapIndexed { i, img ->
            Page(i, chapterUrl, img.absUrl("src"))
        }
    }

    override fun getImageRequest(page: Page): Request = Request.Builder()
        .url(page.imageUrl!!)
        .headers(headers)
        .fetch(Fetch.IMAGE.from(page.url))
        .build()

    override fun getFilterList(data: JsonElement?) = FilterList(
        Filter.Header("NOTE: Ignored if using text search!"),
        Filter.Separator(),
        GenreFilter(),
    )

    companion object {
        private val dateFormat = DateTimeFormatter.ISO_LOCAL_DATE
        private val dateZone = ZoneId.of("America/New_York")
    }
}
