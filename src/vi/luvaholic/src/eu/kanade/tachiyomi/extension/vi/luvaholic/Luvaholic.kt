package eu.kanade.tachiyomi.extension.vi.luvaholic

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.webshield.answerWebShield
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
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class Luvaholic : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = rateLimit(3)
        .answerWebShield("Không vượt qua được bước kiểm tra bot của trang web") { client }

    private suspend fun fetchPage(url: HttpUrl): Document = client.get(url, Fetch.DOCUMENT).asJsoup()

    private suspend fun fetchMangaPage(url: HttpUrl): MangasPage = parseMangaPage(fetchPage(url))

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = fetchPage(baseUrl.toHttpUrl())
        val manga = document.select(".td-hot-slider .comic-card").mapNotNull(::mangaFromCard)
        return MangasPage(manga, hasNextPage = false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("kho-truyen")
            if (page > 1) {
                addPathSegment("page")
                addPathSegment(page.toString())
            }
            addQueryParameter("sort", "new")
        }.build()

        return fetchMangaPage(url)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val url = baseUrl.toHttpUrl().newBuilder().apply {
                addQueryParameter("s", query)
                addQueryParameter("paged", page.toString())
            }.build()
            return fetchMangaPage(url)
        }

        val genreSlug = filters.firstInstanceOrNull<GenreFilter>()?.selectedSlug
        val statusValue = filters.firstInstanceOrNull<StatusFilter>()?.selectedValue
        val sortValue = filters.firstInstanceOrNull<SortFilter>()?.selectedValue ?: "new"

        val builder = baseUrl.toHttpUrl().newBuilder()

        if (genreSlug != null) {
            builder.addPathSegment("category")
            builder.addPathSegment(genreSlug)
            if (page > 1) {
                builder.addPathSegment("page")
                builder.addPathSegment(page.toString())
            }
            builder.addQueryParameter("sort", sortValue)
        } else {
            builder.addPathSegment("kho-truyen")
            if (page > 1) {
                builder.addPathSegment("page")
                builder.addPathSegment(page.toString())
            }
            builder.addQueryParameter("sort", sortValue)
            if (statusValue != null) builder.addQueryParameter("filter", statusValue)
        }

        return fetchMangaPage(builder.build())
    }

    private fun parseMangaPage(document: Document): MangasPage {
        val manga = document.select(".row-cols-2 .col, .row .col").mapNotNull(::mangaFromCard)
        val hasNextPage = document.selectFirst("ul.page-numbers a.next") != null
        return MangasPage(manga, hasNextPage)
    }

    private fun mangaFromCard(element: Element): SManga? {
        val card = if (element.hasAttr("onclick")) element else element.selectFirst("[onclick]") ?: return null
        val url = CARD_URL_REGEX.find(card.attr("onclick"))?.groupValues?.get(1)
            ?: card.selectFirst("a[href]")?.absUrl("href")
            ?: return null

        return SManga(
            url = baseUrl.toHttpUrl().resolve(url)!!.path(),
            title = card.selectFirst("h3")?.text() ?: return null,
            thumbnailUrl = card.selectFirst("img")?.let(::thumbnailFromImg),
        )
    }

    // Not encodedPath: some slugs have an emoji, which is saved as it is
    private fun HttpUrl.path() = pathSegments.joinToString("/", prefix = "/")

    private fun thumbnailFromImg(img: Element): String? {
        img.absUrl("src").takeIf { it.isNotBlank() }?.let { return it }
        val srcset = img.attrOrNull("srcset") ?: return null
        val last = srcset.split(',').lastOrNull()?.trim()?.split(' ')?.firstOrNull()
        return last?.let { if (it.startsWith("http")) it else "$baseUrl$it" }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null

        // Chapter links are /<manga>/<chapter>/.
        val slug = url.pathSegments.first().ifEmpty { return null }
        val manga = SManga(url = "/$slug/", title = "")
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = fetchPage(getMangaUrl(manga).toHttpUrl())
        return SMangaUpdate(mangaDetailsParse(document, manga.url), chapterListParse(document))
    }

    private fun mangaDetailsParse(document: Document, url: String) = SManga(
        url = url,
        title = document.selectFirst("main h1")!!.text(),
        thumbnailUrl = document.selectFirst("main .ratio img.wp-post-image, main img.wp-post-image")
            ?.let(::thumbnailFromImg),
        artist = document.info("Họa sĩ") ?: document.info("Artist"),
        author = document.info("Tác giả"),
        status = parseStatus(document.info("Tình trạng").orEmpty()),
        description = MarkdownDescription.Builder()
            .description(document.selectFirst("main h3:contains(Tóm tắt nội dung) + div"))
            .build(),
        genres = document.select("main a.badge[href*=\"/category/\"]").map { it.text() },
        rating = document.rating(),
        stats = SManga.Stats(views = document.info("Lượt xem")?.parseCount()),
    )

    private fun Document.info(label: String): String? = selectFirst("main .row.g-3 > [class*=col-]:has(.small:contains($label))")
        ?.selectFirst("a, strong")
        ?.text()

    private fun Document.rating(): SManga.Rating? {
        // Without votes the site shows a rating of 0
        val votes = selectFirst(".rating-count")?.text()?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        return SManga.Rating.of(selectFirst(".td-rating-box")?.attr("data-score")?.toDoubleOrNull(), 5, votes)
    }

    private fun parseStatus(value: String): SManga.Status = when {
        value.contains("Hoàn thành", true) -> SManga.Status.COMPLETED
        value.contains("Đang", true) -> SManga.Status.ONGOING
        value.contains("Tạm", true) -> SManga.Status.ON_HIATUS
        value.contains("Drop", true) || value.contains("ngừng", true) -> SManga.Status.DROPPED
        value.contains("Hủy", true) -> SManga.Status.CANCELLED
        else -> SManga.Status.UNKNOWN
    }

    private fun chapterListParse(document: Document): List<SChapter> = document.select("#chapter-list-container a.chap-item")
        .map { element ->
            SChapter(
                url = element.absUrl("href").toHttpUrl().path(),
                name = element.selectFirst("span")!!.text(),
            )
        }
        .reversed()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = fetchPage(getChapterUrl(chapter).toHttpUrl())
        return document.select(".td-chap-images img, #chapter-content-text img")
            .mapIndexedNotNull { index, img ->
                val src = img.absUrl("src").ifBlank { null }
                    ?: img.absUrl("data-src").ifBlank { null }
                    ?: return@mapIndexedNotNull null
                Page(index, imageUrl = src)
            }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = fetchPage(baseUrl.toHttpUrl())
        val genres = document.select(".dropdown-mega .dropdown-menu a[href*=\"/category/\"]")
            .mapNotNull { a ->
                val slug = a.absUrl("href")
                    .toHttpUrl()
                    .pathSegments
                    .filter { it.isNotBlank() }
                    .lastOrNull()
                    ?: return@mapNotNull null
                Genre(a.text(), slug)
            }
            .distinctBy { it.slug }
            .sortedBy { it.name }

        return genres.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        GenreFilter(data?.parseAs<List<Genre>>().orEmpty()),
        StatusFilter(),
        SortFilter(),
    )

    companion object {
        private val CARD_URL_REGEX = Regex("""location\.href='([^']+)'""")
    }
}
