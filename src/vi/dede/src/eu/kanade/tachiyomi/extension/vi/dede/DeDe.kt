package eu.kanade.tachiyomi.extension.vi.dede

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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.textOrNull
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class DeDe : KeiSource() {
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(listingUrl(page, "trending", "/category"))

    private fun listingUrl(page: Int, type: String, categoryPath: String): HttpUrl = "$baseUrl$categoryPath".toHttpUrl().newBuilder()
        .addQueryParameter("type", type)
        .addQueryParameter("page", page.toString())
        .build()

    private suspend fun getMangaList(url: HttpUrl): MangasPage = parseMangaList(client.get(url, Fetch.DOCUMENT).asJsoup())

    private fun parseMangaList(document: Document): MangasPage {
        val mangas = document.select(".list-comic .comic-item").mapNotNull { item ->
            val link = item.selectFirst("a.comic-item__title") ?: return@mapNotNull null
            val href = link.absUrl("href")
            if (!href.contains("/story/") && !href.contains("/cosplay/")) return@mapNotNull null
            val title = link.textOrNull() ?: return@mapNotNull null

            mangaFromHref(href, title, item.selectFirst("a.comic-item__thumb img")?.absUrl("src"))
                ?: return@mapNotNull null
        }

        return MangasPage(mangas, document.selectFirst(".pagination a[rel=next][href]") != null)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(listingUrl(page, "latest", "/category"))

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        if (query.isNotBlank()) {
            if (page > 1) return MangasPage(emptyList(), false)
            return searchManga(query.trim())
        }

        val category = filters.firstInstanceOrNull<CategoryFilter>()?.toPath() ?: "/category/truyen-tranh-han-quoc"
        val type = filters.firstInstanceOrNull<SortFilter>()?.toType() ?: "latest"
        return getMangaList(listingUrl(page, type, category))
    }

    private suspend fun searchManga(query: String): MangasPage {
        val url = "$baseUrl/api/v1/search-comic".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .build()
        val result = client.get(url, Fetch.XHR).parseAs<SearchResponse>()
        if (!result.status) return MangasPage(emptyList(), false)

        val mangas = Jsoup.parseBodyFragment(result.html, baseUrl)
            .select(".searchBox__result-item")
            .mapNotNull { item ->
                val link = item.selectFirst("a.searchBox__result-thumb") ?: return@mapNotNull null
                val href = link.absUrl("href")
                if (!href.contains("/story/") && !href.contains("/cosplay/")) return@mapNotNull null

                val title = item.selectFirst("a.searchBox__result-title")?.attrOrNull("title")
                    ?: return@mapNotNull null

                mangaFromHref(href, title, item.selectFirst("img")?.absUrl("src"))
                    ?: return@mapNotNull null
            }

        return MangasPage(mangas, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host.removePrefix("www.")) return null

        val segments = url.pathSegments
        val type = segments.getOrNull(0)
        if (type != "story" && type != "cosplay") return null
        val slug = segments.getOrNull(1) ?: return null

        val mangaUrl = "/$type/$slug"
        val document = client.get("$baseUrl$mangaUrl", Fetch.DOCUMENT).asJsoup()
        return parseMangaDetails(document, mangaUrl, null).apply {
            initialized = true
        }
    }

    private fun mangaFromHref(href: String, title: String, thumbnailUrl: String?): SManga? {
        val segments = href.toHttpUrlOrNull()?.pathSegments ?: return null
        val type = segments.getOrNull(0)?.takeIf { it == "story" || it == "cosplay" } ?: return null
        val slug = segments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return SManga(
            url = "/$type/$slug",
            title = title,
            thumbnailUrl = thumbnailUrl,
        )
    }

    override fun getFilterList(data: JsonElement?): FilterList = getFilters()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = parseMangaDetails(document, manga.url, manga.title),
            chapters = parseChapterList(document),
        )
    }

    private fun parseMangaDetails(document: Document, url: String, fallbackTitle: String?): SManga {
        val title = document.selectFirst(".if-desc__title h1")?.textOrNull()
            ?: document.selectFirst("h1.h3-title")?.textOrNull()
            ?: fallbackTitle?.takeIf { it.isNotBlank() }
            ?: error("Missing manga title")

        val status = when (document.infoValue("Trạng thái")?.lowercase()) {
            "còn tiếp", "đang tiến hành" -> SManga.Status.ONGOING
            "hoàn thành", "đã hoàn thành" -> SManga.Status.COMPLETED
            "tạm dừng", "tạm ngưng" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }

        return SManga(
            url = url,
            title = title,
            thumbnailUrl = document.selectFirst(".if-thumbnail-img img")?.absUrl("src"),
            author = document.infoValue("Tác giả"),
            genres = document.genres(),
            status = status,
            rating = SManga.Rating.of(document.ratingScore(), max = 5),
            description = MarkdownDescription.Builder()
                .description(document.sectionElement("Tóm tắt"))
                .build(),
            stats = SManga.Stats(
                views = document.viewCount()?.parseCount(),
                likes = document.likeCount()?.parseCount(),
            ),
            contentRating = SManga.ContentRating.Adults,
        )
    }

    private fun Document.ratingScore(): Double? = selectFirst("#rating-score")?.textOrNull()?.toDoubleOrNull()

    private fun Document.viewCount(): String? = selectFirst(".if-desc__interact a:has(img[src*='icon-mat2'])")?.textOrNull()

    private fun Document.likeCount(): String? = selectFirst("#story-like-btn .count_liked")?.textOrNull()

    private fun Document.infoValue(label: String): String? = select(".if-desc__rating")
        .firstOrNull { it.selectFirst(".if-desc-title")?.text() == label }
        ?.selectFirst(".if-desc-info")
        ?.textOrNull()
        ?.takeUnless { it == "N/A" }

    private fun Document.genres(): List<String> {
        val categories = select(".breadcumb_child a.breadcrumb-item[href*='/category/']")
            .mapNotNull { it.textOrNull() }
        val tags = select(".if-desc__tag .if-desc-info a.story-info__tags-item")
            .mapNotNull { it.textOrNull() }
        return (categories + tags).distinct()
    }

    private fun Document.sectionElement(title: String): Element? = select(".if-left-container")
        .firstOrNull { it.selectFirst(".h3-title")?.text() == title }
        ?.selectFirst(".if-left__desc")

    private fun parseChapterList(document: Document): List<SChapter> = document.select(".story-chapter__item").mapNotNull { item ->
        val link = item.selectFirst("a.story-chapter__link") ?: return@mapNotNull null
        val date = item.children().lastOrNull { it.tagName() == "span" }?.text()
        link.toChapter(date)
    }

    private fun Element.toChapter(date: String? = null): SChapter? {
        val href = absUrl("href")
        val segments = href.toHttpUrlOrNull()?.pathSegments ?: return null
        val type = segments.getOrNull(0)?.takeIf { it == "story" || it == "cosplay" } ?: return null
        val mangaSlug = segments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        val chapterSlug = segments.drop(2).joinToString("/").takeIf { it.isNotEmpty() } ?: return null
        val chapterName = attr("title").trim()
        return SChapter(
            url = "/$type/$mangaSlug/$chapterSlug",
            name = chapterName,
            dateUpload = chapterDateFormat.tryParseDate(date, ZoneId.of("Asia/Ho_Chi_Minh")),
        )
    }

    private val chapterDateFormat = DateTimeFormatter.ofPattern("d/M/yyyy", Locale.ROOT)

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return document.select(".rela-story .bxh-item").mapNotNull { item ->
            val link = item.selectFirst("a.bxh-item__thumb") ?: return@mapNotNull null
            val href = link.absUrl("href")
            if (!href.contains("/story/") && !href.contains("/cosplay/")) return@mapNotNull null
            val title = item.selectFirst(".bi__info-title a")?.textOrNull() ?: return@mapNotNull null

            mangaFromHref(href, title, item.selectFirst("img")?.absUrl("src"))
                ?: return@mapNotNull null
        }.filter { it.url != manga.url }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select(".chapter-content img")
            .map { it.absUrl("data-src").ifEmpty { it.absUrl("src") } }
            .mapIndexed { index, url -> Page(index, imageUrl = url) }
    }
}

@Serializable
class SearchResponse(
    val status: Boolean,
    val html: String,
)
