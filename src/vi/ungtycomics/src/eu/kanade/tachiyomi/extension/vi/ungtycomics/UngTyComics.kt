package eu.kanade.tachiyomi.extension.vi.ungtycomics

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
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseCount
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Source
abstract class UngTyComics : KeiSource() {

    override suspend fun getPopularMangaList(page: Int) = getMangaList(page, sort = "views")

    private suspend fun getMangaList(page: Int, query: String = "", genre: String = "", sort: String): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("tim-truyen")
            if (genre.isNotEmpty()) addPathSegment(genre)
            if (query.isNotBlank()) addQueryParameter("keyword", query.trim())
            addQueryParameter("sort", sort)
            addQueryParameter("page", page.toString())
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select(".list-comics .item-comics").map { element ->
            val link = element.selectFirst(".content-title a")!!
            val linkUrl = link.absUrl("href")
            val slug = linkUrl.toHttpUrlOrNull()?.pathSegments?.getOrNull(1).orEmpty()
            SManga(
                url = linkUrl.toStoredPath(),
                title = link.text(),
                thumbnailUrl = element.selectFirst(".content-image img")?.coverUrl(slug),
            )
        }
        return MangasPage(mangas, document.selectFirst(".pagination a:has(.fa-angle-double-right)") != null)
    }

    private fun String.toStoredPath(): String = toHttpUrlOrNull()?.let { it.pathSegments.joinToString("/", prefix = "/") } ?: this

    override suspend fun getLatestMangaList(page: Int) = getMangaList(page, sort = "updated_at")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getMangaList(
        page,
        query,
        filters.firstInstanceOrNull<GenreFilter>()?.value.orEmpty(),
        filters.firstInstanceOrNull<SortFilter>()?.value ?: "views",
    )

    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        if (!isSiteUrl(url)) return MangasPage(emptyList(), false)
        return when (url.pathSegments.first()) {
            "tim-truyen" -> getMangaList(
                page,
                url.queryParameter("keyword").orEmpty(),
                url.pathSegments.getOrNull(1).orEmpty(),
                url.queryParameter("sort") ?: "updated_at",
            )
            "truyen-hot" -> getMangaList(page, sort = "views")
            "truyen-tranh" -> getMangaList(page, sort = "new")
            else -> super.getMangasByUrl(url, page)
        }
    }

    private fun isSiteUrl(url: HttpUrl) = url.host.removePrefix("www.") == baseUrl.toHttpUrl().host

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (!isSiteUrl(url) || url.pathSegments.first() != "truyen") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return null
        val mangaUrl = "/truyen/$slug"
        val document = client.get("$baseUrl$mangaUrl", Fetch.DOCUMENT).asJsoup()
        return mangaDetailsParse(document, mangaUrl, slug).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(mangaDetailsParse(document, manga.url, manga.url.substringAfterLast('/')), chapterListParse(document))
    }

    private fun mangaDetailsParse(document: Document, mangaUrl: String, slug: String): SManga {
        val genres = document.metaInfo("Thể loại")?.select("a")?.map { it.text() }.orEmpty()
        val status = parseStatus(document.metaInfo("Trạng thái")?.text())

        return SManga(
            url = mangaUrl,
            title = document.selectFirst("h1.title-heading")!!.text(),
            thumbnailUrl = document.selectFirst(".comics-thumbnail img")?.coverUrl(slug),
            author = document.metaInfo("Tác giả")?.text()?.takeUnless { it.isEmpty() || it == "Đang cập nhật" },
            status = status,
            updateStrategy = if (status == SManga.Status.COMPLETED) UpdateStrategy.ONLY_FETCH_ONCE else UpdateStrategy.ALWAYS_UPDATE,
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = if (genres.any { it.lowercase() in ADULT_GENRES }) SManga.ContentRating.Adults else null,
            description = MarkdownDescription.Builder()
                .description(document.selectFirst(".comics-description")?.stripSeeMore())
                .build(),
            genres = genres,
            rating = SManga.Rating.of(
                document.selectFirst("#averagerate")?.text()?.toDoubleOrNull(),
                max = 5,
                votes = document.selectFirst("#countrate")?.text()?.toIntOrNull(),
            ),
            stats = SManga.Stats(
                views = document.selectFirst(".comics-info .meta .viewer")?.text()?.parseCount(),
                followers = document.selectFirst(".note-bookmark .number_follow")?.text()?.parseCount(),
            ),
        )
    }

    private fun Element.stripSeeMore(): Element = clone().also { copy ->
        val textNode = copy.getAllElements()
            .flatMap { it.textNodes() }
            .lastOrNull { !it.isBlank }
        textNode?.text(textNode.text().replace(SEE_MORE_REGEX, ""))
    }

    private fun parseStatus(status: String?): SManga.Status {
        val text = status?.lowercase().orEmpty()
        return when {
            "đang tiến hành" in text || "ongoing" in text -> SManga.Status.ONGOING
            "đã đủ bộ" in text || "hoàn thành" in text || "completed" in text -> SManga.Status.COMPLETED
            "tạm ngưng" in text || "hiatus" in text -> SManga.Status.ON_HIATUS
            "hủy" in text || "huỷ" in text -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }

    private fun Document.metaInfo(label: String) = select(".comics-info .meta_item")
        .firstOrNull { it.selectFirst(".meta_label")?.text()?.startsWith(label) == true }
        ?.selectFirst(".meta_info")

    private fun chapterListParse(document: Document) = document.select("#chapter_list .item-chapter").map { element ->
        val link = element.selectFirst(".episode-title a")!!
        SChapter(
            url = link.absUrl("href").toStoredPath(),
            name = link.text(),
            dateUpload = DATE_FORMAT.tryParseDate(element.selectFirst(".episode-date > span:not(.view)")?.text(), ZONE),
            stats = SChapter.Stats(
                views = element.selectFirst(".episode-date span.view")?.text()?.parseCount(),
            ),
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select(".content-container img.chapter-img")
        .mapIndexed { index, img -> Page(index, imageUrl = img.absUrl("data-src").ifEmpty { img.absUrl("src") }) }

    override fun getFilterList(data: JsonElement?) = getFilters()

    // Covers left on the site's former domains no longer load: the site keeps a copy in its covers folder
    private fun Element.coverUrl(slug: String): String? {
        val url = absUrl("data-src").ifEmpty { absUrl("src") }.toHttpUrlOrNull() ?: return null
        if (url.host == baseUrl.toHttpUrl().host || !url.encodedPath.startsWith("/images/comics/")) return url.toString()
        return "$baseUrl/assets/images/covers/$slug.jpg"
    }

    companion object {
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy")
        private val ZONE = ZoneId.of("Asia/Ho_Chi_Minh")
        private val ADULT_GENRES = setOf("adult", "18+", "smut", "nsfw")
        private val SEE_MORE_REGEX = Regex("""(?:\s*[—–-])?\s*Xem\s*Thêm(?:\s*[—–-])?\s*$""", RegexOption.IGNORE_CASE)
    }
}
