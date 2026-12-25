package eu.kanade.tachiyomi.multisrc.hentaireadio

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

abstract class HentaiReadio : KeiSource() {

    private val dateFormatter = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)

    protected fun parseFilteredManga(document: Document): MangasPage {
        val mangas = document.select("div.card:has(.jtip)").map { element ->
            val anchor = element.selectFirst(".title-manga a")!!
            SManga(
                url = getUrlWithoutDomain(anchor.absUrl("href")),
                title = anchor.text(),
                thumbnailUrl = element.selectFirst("img.card-img-top")?.absUrl("src"),
            )
        }
        val hasNextPage = document.selectFirst("ul.pagination li.page-item a.page-link:contains(»)") != null
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = parseFilteredManga(client.get(searchUrl(page, sort = "top-manga"), Fetch.DOCUMENT).asJsoup())

    override suspend fun getLatestMangaList(page: Int): MangasPage = parseFilteredManga(client.get(searchUrl(page, sort = "lastest-chap"), Fetch.DOCUMENT).asJsoup())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = searchUrl(
            page = page,
            keyword = query.ifBlank { null },
            status = filters.firstInstanceOrNull<StatusFilter>()?.toUriPart() ?: "all",
            sort = filters.firstInstanceOrNull<SortFilter>()?.toUriPart() ?: "lastest-chap",
            genre = filters.firstInstanceOrNull<GenreFilter>()?.toUriPart()?.ifBlank { null },
        )
        return parseFilteredManga(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    private fun searchUrl(
        page: Int,
        keyword: String? = null,
        status: String = "all",
        sort: String,
        genre: String? = null,
    ): HttpUrl = baseUrl.toHttpUrl().newBuilder()
        .addQueryParameter("act", "search")
        .apply { keyword?.let { addQueryParameter("f[keyword]", it) } }
        .addQueryParameter("f[status]", status)
        .addQueryParameter("f[sortby]", sort)
        .apply { genre?.let { addQueryParameter("f[genres]", it) } }
        .addQueryParameter("pageNum", page.toString())
        .build()

    protected fun parseMangaDetails(document: Document): SManga = SManga(
        url = "",
        title = document.selectFirst("h1.title-detail")!!.text(),
        author = document.selectFirst(".author p.col-8")?.text()
            ?.takeUnless { it.contains("Updating", ignoreCase = true) },
        status = parseStatus(document.selectFirst(".status p.col-8")?.text()),
        genres = document.select(".kind p.col-8 a").map { it.text() },
        description = MarkdownDescription.Builder()
            .description(document.selectFirst("#summary_shortened"))
            .build(),
        thumbnailUrl = document.selectFirst(".col-image img")?.absUrl("src"),
        altTitles = document.selectFirst(".other-name")?.text()
            ?.split("|")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && !it.contains("Updating", ignoreCase = true) }
            .orEmpty(),
        rating = SManga.Rating.of(
            document.selectFirst("[itemprop=ratingValue]")?.text()?.toDoubleOrNull(),
            document.selectFirst("[itemprop=bestRating]")?.text()?.toDoubleOrNull() ?: 5.0,
            document.selectFirst("[itemprop=ratingCount]")?.text()?.toIntOrNull(),
        ),
        stats = SManga.Stats(
            views = document.selectFirst("li:has(p.name i.fa-eye) p.col-8")?.text()?.replace(",", "")?.toLongOrNull(),
        ),
    )

    override suspend fun getMangaByUrl(url: HttpUrl): SManga {
        if (url.host != baseUrl.toHttpUrl().host) {
            throw Exception("Unsupported URL")
        }

        if (
            url.pathSegments.size !in 1..2 ||
            url.pathSegments[0].isBlank() ||
            url.pathSegments.getOrNull(1)?.isNotBlank() == true
        ) {
            throw Exception("Unsupported URL")
        }

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return parseMangaDetails(document).apply {
            this.url = getUrlWithoutDomain(url.toString())
            initialized = true
        }
    }

    private fun parseStatus(status: String?) = when (status?.lowercase()) {
        "complete", "completed" -> SManga.Status.COMPLETED
        "in process", "ongoing" -> SManga.Status.ONGOING
        "pause", "on hiatus" -> SManga.Status.ON_HIATUS
        else -> SManga.Status.UNKNOWN
    }

    protected fun parseChapterList(document: Document): List<SChapter> = document
        .select("ul#list_chapter_id_detail li.wp-manga-chapter, ul.version-chap li.wp-manga-chapter")
        .map(::chapterFromElement)

    protected fun chapterFromElement(element: Element): SChapter {
        val link = element.selectFirst("a")!!
        return SChapter(
            url = getUrlWithoutDomain(link.absUrl("href")),
            name = link.text(),
            dateUpload = dateFormatter.tryParseDate(
                element.selectFirst(".chapter-release-date i")?.text(),
                ZoneOffset.UTC,
            ),
        )
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            parseMangaDetails(document).apply { url = manga.url },
            parseChapterList(document),
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select(".page-chapter img").mapIndexed { index, img ->
            val url = img.absUrl("data-src").ifEmpty { img.absUrl("src") }
            Page(index, imageUrl = url)
        }
    }

    override fun getFilterList(data: JsonElement?) = getFilters()
}
