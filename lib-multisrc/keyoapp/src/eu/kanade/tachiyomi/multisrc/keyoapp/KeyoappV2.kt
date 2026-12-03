package eu.kanade.tachiyomi.multisrc.keyoapp

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

abstract class KeyoappV2 : KeyoappBase() {

    // ============================== Popular ==============================

    override suspend fun getPopularManga(page: Int) = fetchMangaListPage(page, sort = "popular")

    // ============================== Latest ===============================

    override suspend fun getLatestUpdates(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addQueryParameter("_ajax", "recent-chapters")
            .addQueryParameter("page", page.toString())
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("article.ru-card").filterNot { it.isNovel() }.map { it.toLatestSManga() }
        val hasNextPage = document.selectFirst("button[aria-label=\"Next recently updated page\"]:not([disabled])") != null
        return MangasPage(mangas, hasNextPage)
    }

    private fun Element.toLatestSManga() = SManga.create().apply {
        val link = selectFirst("h2.ru-title > a")!!
        setUrlWithoutDomain(link.absUrl("href"))
        title = link.text()
        thumbnail_url = selectFirst("img.ru-cover-img")?.attrOrNull("data-src")
    }

    // ============================== Search ===============================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = fetchMangaListPage(page, query = query, filters = filters)

    private suspend fun fetchMangaListPage(
        page: Int,
        query: String? = null,
        filters: FilterList = FilterList(),
        sort: String? = null,
    ): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addQueryParameter("_ajax", "search")
            query?.takeIf(String::isNotBlank)?.let { addQueryParameter("q", it) }
            sort?.let { addQueryParameter("sort", it) }
            addQueryParameter("offset", ((page - 1) * 20).toString())

            filters.filterIsInstance<SelectFilter>().forEach { it.addToUri(this) }
            filters.filterIsInstance<MultiSelectFilter>().forEach { it.addToUri(this) }
        }.build()

        val data = client.get(url, Fetch.XHR).parseAs<AjaxSearchResponseDto>()
        val mangas = data.html.asJsoup(baseUrl).select("a.group[href]").filterNot { it.isNovel() }.map { it.toSManga() }
        return MangasPage(mangas, data.hasMore)
    }

    private fun Element.toSManga() = SManga.create().apply {
        setUrlWithoutDomain(absUrl("href"))
        title = selectFirst("h2")!!.text()
        thumbnail_url = selectFirst("img")?.attrOrNull("data-src")
    }

    // ========================= Details + Chapters ========================

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        url.pathSegments.filter(String::isNotEmpty).singleOrNull() ?: return null

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()

        val slug = document.selectFirst("[data-series-uid]")?.attr("data-series-slug")
        val (seriesDocument, seriesSlug) = if (slug != null) {
            document to slug
        } else {
            // Series slug from a chapter page
            val chapterSeriesSlug = document.selectFirst("#sidebar-ch-list[data-series-slug]")?.attr("data-series-slug")
                ?: return null
            client.get(seriesUrl(chapterSeriesSlug), Fetch.DOCUMENT).asJsoup() to chapterSeriesSlug
        }
        if (seriesDocument.isNovel()) return null
        return parseMangaDetails(seriesDocument, seriesSlug).apply { initialized = true }
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.url.trim('/').substringAfterLast('/')

        return SMangaUpdate(
            manga = {
                if (fetchDetails) {
                    val document = client.get(seriesUrl(slug), Fetch.DOCUMENT).asJsoup()
                    if (document.selectFirst("[data-series-uid]") == null) {
                        throw Exception("Series not found")
                    }
                    parseMangaDetails(document, slug)
                } else {
                    manga
                }
            },
            chapters = { if (fetchChapters) fetchChapterList(slug) else chapters },
        )
    }

    private fun seriesUrl(slug: String): HttpUrl = baseUrl.toHttpUrl().newBuilder().addPathSegment(slug).build()

    protected open fun parseMangaDetails(document: Document, slug: String): SManga = SManga.create().apply {
        url = seriesUrl(slug).encodedPath
        title = document.selectFirst("h1")!!.text()
        description = MarkdownDescription.Builder()
            .description(document.selectFirst("#series-desc"), keepNewlines = true)
            .build()
        thumbnail_url = document.selectFirst("meta[property=og:image]")?.attrOrNull("content")
        genre = document.select("a[href*=\"?browse&tag\"]").eachText().joinToString().ifBlank { null }
        // l2 layout: "By Author, Artist, Artist2"
        val byline = document.selectFirst("p.l2-by")?.textOrNull()?.removePrefix("By ")
        author = metaValue(document, "Author") ?: byline?.substringBefore(",")?.trim()
        artist = metaValue(document, "Artist") ?: byline?.substringAfter(",", "")?.trim()?.ifEmpty { null }
        status = document.selectFirst(":matchesOwn((?i)^(ongoing|completed|dropped|paused|hiatus)(\\s+series)?$)").parseStatus()
    }

    private fun metaValue(document: Document, label: String): String? = (
        document.selectFirst("span.text-xs:containsOwn($label)")?.parent()?.nextElementSibling()
            ?: document.selectFirst(".l3-person:has(.l3-role:containsOwn($label)) .truncate")
        )?.textOrNull()

    private suspend fun fetchChapterList(slug: String): List<SChapter> {
        val apiUrl = baseUrl.toHttpUrl().newBuilder()
            .addQueryParameter("_chapters_html", "1")
            .addQueryParameter("series_slug", slug)
            .build()

        val data = client.get(apiUrl, Fetch.XHR).parseAs<ChaptersResponseDto>()
        val rowsDocument = data.rowsHtml.asJsoup(baseUrl)

        return rowsDocument.select("a.chapter-row[href]")
            .filter { showPaidChapters || it.attr("data-ch-locked") != "1" }
            .map { element ->
                val locked = element.attr("data-ch-locked") == "1"
                val label = element.attr("data-ch-label")
                SChapter.create().apply {
                    setUrlWithoutDomain(element.absUrl("href"))
                    name = if (locked) "🔒 $label" else label
                    element.selectFirst(".ch-date-row span:last-child")?.text()?.let { date_upload = it.parseDate() }
                }
            }
    }

    // =============================== Pages ===============================

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("#strip-reader img.reader-page")
        .mapIndexed { i, element -> Page(i, imageUrl = element.absUrl("src")) }

    // ============================== Filters ==============================

    override suspend fun fetchFilterData(): JsonElement {
        val url = baseUrl.toHttpUrl().newBuilder().addQueryParameter("browse", "1").build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val groups = document.select("[id^=fsel-]:has(a[role=option])").mapNotNull { group ->
            val options = group.select("a[role=option][href]").map { it.text().replaceFirstChar(Char::uppercase) to it.absUrl("href").toHttpUrl() }
            val param = options.firstNotNullOfOrNull { (_, optionUrl) -> optionUrl.queryParameterNames.firstOrNull { it != "browse" } }
                ?: return@mapNotNull null
            FilterGroupDto(
                name = document.selectFirst("#${group.id()}-label")!!.text(),
                param = param,
                options = options.map { (name, optionUrl) -> name to optionUrl.queryParameter(param).orEmpty() }.filterNot { it.second == "novel" },
            )
        }
        if (groups.isEmpty()) throw Exception("Filters not found")
        return groups.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        data?.parseAs<List<FilterGroupDto>>().orEmpty().map {
            if (it.param.endsWith("[]")) MultiSelectFilter(it.name, it.param, it.options.toMap()) else SelectFilter(it.name, it.param, it.options)
        },
    )
}
