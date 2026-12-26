package eu.kanade.tachiyomi.extension.vi.lxmangaorg

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class LxMangaOrg : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        rateLimit(5)
    }

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage = parseMangaPage(
        client.get(pagedUrl("/truyen-tranh-hot", page), Fetch.DOCUMENT),
        page,
    )

    // ============================== Latest ================================

    override suspend fun getLatestMangaList(page: Int): MangasPage = parseMangaPage(
        client.get(pagedUrl("/moi-cap-nhat", page), Fetch.DOCUMENT),
        page,
    )

    // ============================== Search ================================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = if (query.isNotBlank()) {
            baseUrl.toHttpUrl().newBuilder()
                .addQueryParameter("s", query)
                .build()
        } else {
            val path = filters.firstInstanceOrNull<ClassificationFilter>()?.selectedPath()
                ?: filters.firstInstanceOrNull<GenreFilter>()?.selectedPath()
                ?: filters.firstInstanceOrNull<DoujinshiFilter>()?.selectedPath()
                ?: filters.firstInstanceOrNull<AuthorFilter>()?.selectedPath()
                ?: "/moi-cap-nhat"
            "$baseUrl$path".toHttpUrl()
        }

        return parseMangaPage(client.get(pagedUrl(url, page), Fetch.DOCUMENT), page)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null

        val mangaPath = when {
            url.pathSegments.size == 1 && url.pathSegments[0].endsWith(".html") -> url.encodedPath
            url.pathSegments.size == 2 && url.pathSegments[1].endsWith(".html") -> "/${url.pathSegments[0]}.html"
            else -> return null
        }

        val document = client.get("$baseUrl$mangaPath", Fetch.DOCUMENT).asJsoup()
        return parseMangaDetails(document, mangaPath).apply { initialized = true }
    }

    private fun parseMangaPage(response: Response, page: Int): MangasPage {
        val document = response.asJsoup()
        val mangaList = document.select("a.comic-link[href$=.html]")
            .distinctBy { it.absUrl("href") }
            .map(::mangaFromElement)
        val hasNextPage = document.select("a.page-link[data-page=${page + 1}]").isNotEmpty()

        return MangasPage(mangaList, hasNextPage)
    }

    private fun mangaFromElement(titleElement: Element): SManga {
        val card = titleElement.closest("div.card")
        val thumbnail = card?.selectFirst("a.comic-tmb img.card-img-top")
        val href = titleElement.absUrl("href")

        return SManga(
            url = href.toHttpUrlOrNull()?.encodedPath ?: href,
            title = titleElement.text(),
            thumbnailUrl = thumbnail?.absUrl("data-src")
                ?.ifEmpty { thumbnail.absUrl("src") }
                ?.ifEmpty { null },
        )
    }

    // ============================== Details ===============================

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            if (fetchDetails) {
                val document = client.get("$baseUrl${manga.url}", Fetch.DOCUMENT).asJsoup()
                parseMangaDetails(document, manga.url)
            } else {
                manga
            }
        },
        chapters = {
            if (fetchChapters) {
                val document = client.get("$baseUrl${manga.url}", Fetch.DOCUMENT).asJsoup()
                fetchChapterList(document, manga.url)
            } else {
                chapters
            }
        },
    )

    private fun parseMangaDetails(document: Document, url: String): SManga {
        val metadata = listOf("Danh mục", "Thể loại", "Quốc gia")
            .flatMap { label -> document.detailLinks(label) }
            .map { it.text() }
            .distinct()
        val statusText = document.select("h5").text().lowercase()
        val title = document.selectFirst("h1.comic-title")!!.text()
        val altTitles = document.selectFirst(".comic-title-container p.text-muted")?.text().orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(title, ignoreCase = true) }
            .distinct()
        val country = document.detailLinks("Quốc gia").joinToString { it.text() }.ifBlank { null }
        val rating = ratingLegendRegex.find(document.selectFirst(".kksr-legend")?.text().orEmpty())?.groupValues?.let { values ->
            val score = values[1].replace(',', '.').toDoubleOrNull()
            val votes = values[2].parseCount()
            if (score != null && score > 0 && (votes ?: 0) > 0) {
                SManga.Rating.of(score, 5, votes)
            } else {
                null
            }
        }
        val descParagraphs = document.select("h2.fs-4")
            .firstOrNull { it.text().contains("Nội Dung Chính") }
            ?.parent()
            ?.select("p")
            ?.map { it.text() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

        return SManga(
            url = url,
            title = title,
            altTitles = altTitles,
            thumbnailUrl = document.selectFirst("img.img-thumbnail[alt]")?.absUrl("src"),
            author = document.detailLinks("Tác giả").joinToString { it.text() }.ifBlank { null },
            genres = metadata,
            originalLanguage = when (country) {
                "Nhật Bản" -> "ja"
                "Hàn Quốc" -> "ko"
                "Trung Quốc" -> "zh"
                "Việt Nam" -> "vi"
                else -> null
            },
            contentRating = SManga.ContentRating.Adults,
            status = when {
                "đã hoàn thành" in statusText -> SManga.Status.COMPLETED
                "đang tiến hành" in statusText -> SManga.Status.ONGOING
                else -> SManga.Status.UNKNOWN
            },
            description = MarkdownDescription.Builder()
                .description(descParagraphs.joinToString("\n\n"))
                .build(),
            rating = rating,
            stats = SManga.Stats(
                views = document.select("div.fw-semibold.d-flex.align-items-center")
                    .firstOrNull { it.text().contains("lượt xem") }
                    ?.text()
                    ?.parseCount(),
                followers = followCount(document, "Theo dõi")?.toLong(),
            ),
            extraInfo = listOfNotNull(
                country?.let { SManga.ExtraInfo("Quốc gia", it) },
                followCount(document, "Chương")?.let { SManga.ExtraInfo("Số chương", it.toString()) },
            ),
        )
    }

    private fun followCount(document: Document, label: String): Int? = document
        .select("p.small.text-muted.mb-0")
        .firstOrNull { it.text() == label }
        ?.parent()
        ?.selectFirst("p.h5")
        ?.text()
        ?.toIntOrNull()

    private val ratingLegendRegex = Regex("""([0-9]+(?:[.,][0-9]+)?)\s*/\s*5\s*-\s*\(\s*([0-9.,]+)\s*bình chọn\)""")
    private val chapterNumberRegex = Regex("""(?i)(?:^|\s)(?:c|chap(?:ter)?|chương|chuong)\s*([0-9]+(?:\.[0-9]+)?)\b""")

    private fun Document.detailLinks(label: String): List<Element> = select("div.comic-details__item")
        .firstOrNull { item ->
            item.children().firstOrNull { it.hasClass("comic-details__label") }?.text() == label
        }
        ?.children()
        ?.firstOrNull { it.hasClass("comic-details__item_links") }
        ?.select("a")
        .orEmpty()

    private suspend fun fetchChapterList(document: Document, mangaUrl: String): List<SChapter> {
        val mangaId = document.selectFirst("meta[name=post-id]")?.attr("content")
            ?: document.selectFirst("script:containsData(post_id)")?.data()
                ?.let { postIdRegex.find(it)?.groupValues?.get(1) }
            ?: return emptyList()
        val nonce = document.selectFirst("#chapters_list_nonce")?.attr("value")
            ?: return emptyList()
        val body = FormBody.Builder()
            .add("action", "baka_ajax")
            .add("type", "get_chapters_list")
            .add("id", mangaId)
            .add("chap", "0")
            .add("chapters_list_nonce", nonce)
            .build()
        val ajaxHeaders = headersBuilder()
            .set("X-Requested-With", "XMLHttpRequest")
            .build()

        return client.post("$baseUrl/wp-admin/admin-ajax.php", ajaxHeaders, Fetch.XHR.from("$baseUrl$mangaUrl"), body)
            .parseAs<ChapterListResponse>()
            .data
            .chapters
            .map { chapter ->
                val chapterName = chapter.title
                SChapter(
                    url = chapter.link.toHttpUrlOrNull()?.encodedPath ?: chapter.link,
                    name = chapterName,
                    number = chapterNumberRegex.find(chapterName)?.groupValues?.get(1)?.toDoubleOrNull() ?: Double.NaN,
                )
            }
    }

    // =============================== Pages ================================

    override suspend fun getPageList(chapter: SChapter): List<Page> = client
        .get("$baseUrl${chapter.url}", Fetch.DOCUMENT)
        .asJsoup()
        .select("img[alt^=Trang truyện]")
        .mapIndexed { index, element ->
            Page(index, imageUrl = element.absUrl("src"))
        }

    // ============================== Filters ===============================

    override val supportsFilterFetching: Boolean get() = true

    override suspend fun fetchFilterData(): JsonElement = coroutineScope {
        val classifications = async { fetchClassifications() }
        val genres = async { fetchSitemapOptions("/genre-sitemap.xml", "/genre/") }
        val doujinshi = async { fetchSitemapOptions("/doujinshi-sitemap.xml", "/doujinshi/") }
        val authors = async { fetchDirectoryPage("/tac-gia", "/artist/") }

        FilterData(
            classifications = classifications.await(),
            genres = genres.await(),
            doujinshi = doujinshi.await(),
            authors = authors.await(),
        ).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filterData = data?.parseAs<FilterData>() ?: return FilterList()
        return getFilters(filterData)
    }

    private suspend fun fetchClassifications(): List<FilterOption> = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        .select("a[href]")
        .mapNotNull { element ->
            val url = element.absUrl("href").toHttpUrlOrNull() ?: return@mapNotNull null
            val path = buildString {
                append(url.encodedPath)
                url.encodedQuery?.let { append('?', it) }
            }
            val isClassification = path == "/moi-cap-nhat" ||
                path == "/truyen-tranh-hot" ||
                path == "/da-hoan-thanh" ||
                path.startsWith("/moi-cap-nhat?sort=") ||
                path.startsWith("/category/")

            if (isClassification && element.text().isNotEmpty()) {
                FilterOption(element.text(), path)
            } else {
                null
            }
        }
        .distinctBy { it.path }

    private suspend fun fetchSitemapOptions(sitemapPath: String, optionPath: String): List<FilterOption> = client
        .get("$baseUrl$sitemapPath", Fetch.DOCUMENT)
        .asJsoup()
        .select("loc")
        .mapNotNull { element ->
            val url = element.text().toHttpUrlOrNull() ?: return@mapNotNull null
            if (!url.encodedPath.startsWith(optionPath)) return@mapNotNull null

            val name = url.pathSegments.last()
                .replace('-', ' ')
                .replaceFirstChar { it.titlecase() }
            FilterOption(name, url.encodedPath)
        }
        .distinctBy { it.path }

    private suspend fun fetchDirectoryPage(directoryPath: String, optionPath: String): List<FilterOption> = parseDirectoryOptions(client.get("$baseUrl$directoryPath", Fetch.DOCUMENT).asJsoup(), optionPath)

    private fun parseDirectoryOptions(document: Document, optionPath: String): List<FilterOption> = document
        .select("div.channel-item__name_details a[href*=$optionPath]")
        .map { element -> FilterOption(element.text(), element.absUrl("href").toHttpUrl().encodedPath) }
        .filter { it.name.isNotEmpty() }
        .distinctBy { it.path }

    // ============================= Utilities ==============================

    private fun pagedUrl(path: String, page: Int): HttpUrl = pagedUrl("$baseUrl$path".toHttpUrl(), page)

    private fun pagedUrl(url: HttpUrl, page: Int): HttpUrl {
        if (page <= 1) return url

        return url.newBuilder()
            .encodedPath("${url.encodedPath.trimEnd('/')}/page/$page")
            .build()
    }

    private val postIdRegex = Regex("""post_id["']?\s*:\s*["'](\d+)["']""")
}
