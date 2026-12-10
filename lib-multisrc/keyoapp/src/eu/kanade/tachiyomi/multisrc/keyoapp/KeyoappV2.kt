package eu.kanade.tachiyomi.multisrc.keyoapp

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

abstract class KeyoappV2 : KeyoappBase() {

    override suspend fun getPopularMangaList(page: Int) = fetchMangaListPage(page, sort = "popular")

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addQueryParameter("_ajax", "recent-chapters")
            .addQueryParameter("page", page.toString())
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("article.ru-card").filterNot { it.isNovel() }.map { it.toLatestSManga() }
        // The site renamed the pager label from "Next recently updated page" to "Next page of Recently Updated".
        val hasNextPage = document.selectFirst("button[aria-label^=Next]:not([disabled])") != null
        return MangasPage(mangas, hasNextPage)
    }

    private fun Element.toLatestSManga() = SManga.create().apply {
        val link = selectFirst("h2.ru-title > a")!!
        setUrlWithoutDomain(link.absUrl("href"))
        title = link.text()
        thumbnailUrl = selectFirst("img.ru-cover-img")?.attrOrNull("data-src")
    }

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
        thumbnailUrl = selectFirst("img")?.attrOrNull("data-src")
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        url.pathSegments.filter(String::isNotEmpty).singleOrNull() ?: return null

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()

        val slug = document.seriesSlugOrNull()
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

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val memoSlug = manga.memo["slug"]?.stringOrNull
        // V1 urls: /series/<slug or series uid>/
        val isV1Url = manga.url.startsWith("/series/")
        val v1Document = if (memoSlug == null && isV1Url) fetchSeriesDocument(manga.url.trim('/').substringAfterLast('/')) else null
        val slug = memoSlug ?: v1Document?.seriesSlugOrNull() ?: manga.url.trim('/').substringAfterLast('/')

        return SMangaUpdate(
            manga = {
                val details = if (fetchDetails) parseMangaDetails(v1Document ?: fetchSeriesDocument(slug), slug) else manga
                details.apply {
                    if (isV1Url) memo = buildJsonObject { put("slug", slug) }
                }
            },
            chapters = { if (fetchChapters) fetchChapterList(slug) else chapters },
        )
    }

    private fun seriesUrl(slug: String): HttpUrl = baseUrl.toHttpUrl().newBuilder().addPathSegment(slug).build()

    private suspend fun fetchSeriesDocument(slug: String): Document {
        val document = client.get(seriesUrl(slug), Fetch.DOCUMENT).asJsoup()
        if (document.seriesSlugOrNull() == null) {
            throw Exception("Series not found, migrate the entry")
        }
        return document
    }

    private fun Document.seriesSlugOrNull(): String? = selectFirst("[data-series-uid][data-series-slug]")?.attr("data-series-slug")?.ifEmpty { null }

    private fun parseMangaDetails(document: Document, slug: String): SManga {
        // l2 layout: "By Author, Artist, Artist2"
        val byline = document.selectFirst("p.l2-by")?.textOrNull()?.removePrefix("By ")
        return SManga(
            url = seriesUrl(slug).encodedPath,
            title = document.selectFirst("h1")!!.text(),
            thumbnailUrl = document.selectFirst("meta[property=og:image]")?.attrOrNull("content"),
            author = metaValue(document, "Author") ?: byline?.substringBefore(",")?.trim(),
            artist = metaValue(document, "Artist") ?: byline?.substringAfter(",", "")?.trim()?.ifEmpty { null },
            status = document.selectFirst(":matchesOwn((?i)^(ongoing|completed|dropped|paused|hiatus)(\\s+series)?$)").parseStatus(),
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("#series-desc"), keepNewlines = true)
                .build(),
            genre = document.select("a[href*=\"?browse&tag\"]").eachText().joinToString().ifBlank { null },
        )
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
                    element.attr("data-ch-date").toLongOrNull()?.let { dateUpload = it * 1000 }
                    thumbnail = element.absUrl("data-ch-cover").ifEmpty { null }?.let { SChapter.Thumbnail(it) }
                }
            }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("#strip-reader img.reader-page")
        .mapIndexed { i, element -> Page(i, imageUrl = element.absUrl("src")) }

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
