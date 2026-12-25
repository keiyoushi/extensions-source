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
import keiyoushi.utils.asJsoup
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

abstract class HentaiReadio : KeiSource() {

    private val dateFormatter by lazy {
        DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)
    }

    protected fun parseFilteredManga(document: Document): MangasPage {
        val mangas = document.select("div.card:has(.jtip)").map { element ->
            SManga.create().apply {
                val anchor = element.selectFirst(".title-manga a")!!
                title = anchor.text()
                setUrlWithoutDomain(anchor.attr("href"))
                thumbnailUrl = element.selectFirst("img.card-img-top")?.absUrl("src")
            }
        }
        val hasNextPage = document.selectFirst("ul.pagination li.page-item a.page-link:contains(»)") != null
        return MangasPage(mangas, hasNextPage)
    }

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = client.get("$baseUrl/?act=search&f[status]=all&f[sortby]=top-manga&pageNum=$page", Fetch.DOCUMENT).asJsoup()
        return parseFilteredManga(document)
    }

    // =============================== Latest ===============================

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val document = client.get("$baseUrl/?act=search&f[status]=all&f[sortby]=lastest-chap&pageNum=$page", Fetch.DOCUMENT).asJsoup()
        return parseFilteredManga(document)
    }

    // =============================== Search ===============================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addQueryParameter("act", "search")
            .addQueryParameter("pageNum", page.toString())

        if (query.isNotEmpty()) {
            url.addQueryParameter("f[keyword]", query)
        }

        var statusAdded = false
        var sortAdded = false

        filters.forEach { filter ->
            when (filter) {
                is StatusFilter -> {
                    url.addQueryParameter("f[status]", filter.toUriPart())
                    statusAdded = true
                }
                is SortFilter -> {
                    url.addQueryParameter("f[sortby]", filter.toUriPart())
                    sortAdded = true
                }
                is GenreFilter -> {
                    val genre = filter.toUriPart()
                    if (genre.isNotEmpty()) {
                        url.addQueryParameter("f[genres]", genre)
                    }
                }
                else -> {}
            }
        }

        if (!statusAdded) url.addQueryParameter("f[status]", "all")
        if (!sortAdded) url.addQueryParameter("f[sortby]", "lastest-chap")

        val document = client.get(url.build(), Fetch.DOCUMENT).asJsoup()
        return parseFilteredManga(document)
    }

    // ============================== Details ===============================

    protected fun parseMangaDetails(document: Document): SManga = SManga.create().apply {
        title = document.selectFirst("h1.title-detail")!!.text()
        author = document.selectFirst(".author p.col-8")?.text()
            ?.takeUnless { it.contains("Updating", ignoreCase = true) }
        status = parseStatus(document.selectFirst(".status p.col-8")?.text())
        genres = document.select(".kind p.col-8 a").map { it.text() }
        description = document.selectFirst("#summary_shortened")?.text()
        thumbnailUrl = document.selectFirst(".col-image img")?.absUrl("src")
        altTitles = document.selectFirst(".other-name")?.text()
            ?.split("|")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && !it.contains("Updating", ignoreCase = true) }
            .orEmpty()
        initialized = true
    }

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
        return parseMangaDetails(document).apply { setUrlWithoutDomain(url.toString()) }
    }

    private fun parseStatus(status: String?) = when (status?.trim()?.lowercase()) {
        "complete", "completed" -> SManga.Status.COMPLETED
        "in process", "ongoing" -> SManga.Status.ONGOING
        "pause", "on hiatus" -> SManga.Status.ON_HIATUS
        else -> SManga.Status.UNKNOWN
    }

    // ============================== Chapters ==============================

    protected fun parseChapterList(document: Document): List<SChapter> = document
        .select("ul#list_chapter_id_detail li.wp-manga-chapter, ul.version-chap li.wp-manga-chapter")
        .map(::chapterFromElement)

    protected fun chapterFromElement(element: Element): SChapter = SChapter.create().apply {
        val link = element.selectFirst("a")!!
        setUrlWithoutDomain(link.attr("href"))
        name = link.text()
        dateUpload = runCatching {
            element.selectFirst(".chapter-release-date i")?.text()?.trim()?.let {
                LocalDate.parse(it, dateFormatter)
                    .atStartOfDay(ZoneOffset.UTC)
                    .toInstant()
                    .toEpochMilli()
            }
        }.getOrNull() ?: 0L
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(baseUrl + manga.url, Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseMangaDetails(document), parseChapterList(document))
    }

    // =============================== Pages ================================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(baseUrl + chapter.url, Fetch.DOCUMENT).asJsoup()
        return document.select(".page-chapter img").mapIndexed { index, img ->
            // Prefer data-src (lazy-loaded) over src which may be a placeholder
            val url = img.absUrl("data-src").ifEmpty { img.absUrl("src") }
            Page(index, "", url)
        }
    }

    // =============================== Filters ==============================

    override fun getFilterList(data: JsonElement?) = getFilters()
}
