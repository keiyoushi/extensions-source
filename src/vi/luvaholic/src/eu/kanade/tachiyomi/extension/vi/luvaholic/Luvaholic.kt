package eu.kanade.tachiyomi.extension.vi.luvaholic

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
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseCount
import keiyoushi.utils.runWebView
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds

@Source
abstract class Luvaholic : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = apply {
        rateLimit(3)
    }

    // =============================== Verify ================================

    // The splash check only answers browser TLS; one WebView run sets its cookie for the rest of the session.
    private val needsVerification = AtomicBoolean(false)

    private fun Document.isVerificationPage() = selectFirst("script:contains(wsidchk)") != null

    private suspend fun fetchPage(url: HttpUrl): Document {
        val page = client.get(url, Fetch.DOCUMENT).asJsoup()
        if (!page.isVerificationPage()) return page
        passVerificationIfChecked(page)
        return client.get(url, Fetch.DOCUMENT).asJsoup()
    }

    private suspend fun fetchMangaPage(url: HttpUrl): MangasPage = parseMangaPage(fetchPage(url))

    private suspend fun passVerificationIfChecked(page: Document) {
        if (!page.isVerificationPage() || !needsVerification.compareAndSet(false, true)) return
        try {
            runWebView<Unit>(timeout = 15.seconds) {
                onPageStarted { url -> if (url != "$baseUrl/") resolve(Unit) }
                loadUrl("$baseUrl/")
            }
        } catch (e: Exception) {
            needsVerification.set(false)
            throw e
        }
    }

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = fetchPage(baseUrl.toHttpUrl())
        val manga = document.select(".td-hot-slider .comic-card").mapNotNull(::mangaFromCard)
        return MangasPage(manga, hasNextPage = false)
    }

    // =============================== Latest ===============================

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

    // =============================== Search ===============================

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

    private val onclickUrlRegex = Regex("""location\.href='([^']+)'""")

    private fun mangaFromCard(element: Element): SManga? {
        val card = if (element.hasAttr("onclick")) element else element.selectFirst("[onclick]") ?: return null
        val onclick = card.attr("onclick")
        val url = onclickUrlRegex.find(onclick)?.groupValues?.get(1)
            ?: card.selectFirst("a[href]")?.absUrl("href")
            ?: return null

        val title = card.selectFirst("h3")?.text()?.takeIf(String::isNotEmpty) ?: return null
        val thumbnail = card.selectFirst("img")?.let(::thumbnailFromImg)

        return SManga(
            url = url.toHttpUrlOrNull()?.encodedPath ?: url,
            title = title,
            thumbnailUrl = thumbnail,
        )
    }

    private fun thumbnailFromImg(img: Element): String? {
        img.absUrl("src").takeIf { it.isNotBlank() }?.let { return it }
        val srcset = img.attrOrNull("srcset") ?: return null
        val last = srcset.split(',').lastOrNull()?.trim()?.split(' ')?.firstOrNull()
        return last?.let { if (it.startsWith("http")) it else "$baseUrl$it" }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null

        val segments = url.pathSegments.filter { it.isNotBlank() }
        if (segments.isEmpty()) return null

        var document = fetchPage(url)

        val mangaUrl = if (document.selectFirst("#chapter-list-container") == null && segments.size > 1) {
            "$baseUrl/${segments.dropLast(1).last()}/"
        } else {
            url.toString()
        }

        if (mangaUrl != url.toString()) {
            document = fetchPage(mangaUrl.toHttpUrl())
        }

        return mangaDetailsParse(document, mangaUrl.toHttpUrl().encodedPath).apply {
            initialized = true
        }
    }

    // =========================== Manga Details ============================

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = if (fetchDetails || fetchChapters) {
            fetchPage(getMangaUrl(manga).toHttpUrl())
        } else {
            null
        }

        return SMangaUpdate(
            manga = {
                if (fetchDetails && document != null) {
                    mangaDetailsParse(document, manga.url)
                } else {
                    manga
                }
            },
            chapters = {
                if (fetchChapters && document != null) {
                    chapterListParse(document, scanlatorsFrom(document))
                } else {
                    chapters
                }
            },
        )
    }

    private fun scanlatorsFrom(document: Document): List<String> {
        val text = document.selectFirst("main h3:contains(Tóm tắt nội dung) + div")
            ?.wholeText()
            ?: return emptyList()
        val match = teamRegex.find(text) ?: return emptyList()
        return match.groupValues[1].split('\n')
            .firstOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let(::listOf)
            .orEmpty()
    }

    private val teamRegex = Regex("""dịch bởi\s+([^\n]+)""", RegexOption.IGNORE_CASE)

    private fun mangaDetailsParse(document: Document, url: String): SManga {
        var authorName: String? = null
        var artistName: String? = null
        var statusValue: SManga.Status = SManga.Status.UNKNOWN
        var views: Long? = null
        var chapterCount: String? = null
        document.select("main .row.g-3 > [class*=col-]").forEach { block ->
            val label = block.selectFirst(".small")?.text().orEmpty()
            val value = block.selectFirst("a, strong")?.text().orEmpty()
            when {
                label.contains("Tác giả", true) -> authorName = value
                label.contains("Họa sĩ", true) || label.contains("Artist", true) -> artistName = value
                label.contains("Tình trạng", true) -> statusValue = parseStatus(value)
                label.contains("Lượt xem", true) -> views = value.parseCount()
                label.contains("Số chương", true) -> chapterCount = value.takeIf { it.isNotEmpty() }
            }
        }

        val genres = document.select("main a.badge[href*=\"/category/\"]")
            .map { it.text() }
            .filter { it.isNotEmpty() }
        val ratingScore = document.selectFirst(".rating-val")?.text()?.replace(',', '.')?.toDoubleOrNull()
        val ratingVotes = document.selectFirst(".rating-count")?.text()?.parseCount()
        val rating = if (ratingScore != null && ratingScore > 0 && (ratingVotes ?: 0) > 0) {
            SManga.Rating.of(ratingScore, 5, ratingVotes)
        } else {
            null
        }

        val descContainer = document.selectFirst("main h3:contains(Tóm tắt nội dung) + div")
        val descriptionText = descContainer?.let { container ->
            val paragraphs = container.select("p")
            if (paragraphs.isNotEmpty()) {
                paragraphs.joinToString("\n\n") { it.text() }
            } else {
                container.text()
            }
        }

        return SManga(
            url = url,
            title = document.selectFirst("main h1")!!.text(),
            thumbnailUrl = document.selectFirst("main .ratio img.wp-post-image, main img.wp-post-image")
                ?.let(::thumbnailFromImg),
            author = authorName,
            artist = artistName,
            genres = genres,
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = if (genres.any { it in adultGenres }) SManga.ContentRating.Adults else null,
            status = statusValue,
            description = MarkdownDescription.Builder()
                .description(descriptionText)
                .build(),
            rating = rating,
            stats = SManga.Stats(views = views),
            extraInfo = listOfNotNull(
                chapterCount?.let { SManga.ExtraInfo("Số chương", it) },
                scanlatorsFrom(document).takeIf { it.isNotEmpty() }
                    ?.let { SManga.ExtraInfo("Nhóm dịch", it) },
            ),
        )
    }

    private val adultGenres = setOf("18+", "Adult", "Smut", "Hentai", "NSFW")

    private fun parseStatus(value: String): SManga.Status = when {
        value.contains("Hoàn thành", true) -> SManga.Status.COMPLETED
        value.contains("Đang cập nhật", true) -> SManga.Status.ONGOING
        value.contains("Tạm", true) -> SManga.Status.ON_HIATUS
        value.contains("Drop", true) -> SManga.Status.DROPPED
        value.contains("Hủy", true) -> SManga.Status.CANCELLED
        else -> SManga.Status.UNKNOWN
    }

    private fun chapterListParse(document: Document, scanlators: List<String>): List<SChapter> = document.select("#chapter-list-container a.chap-item").map { element ->
        val href = element.absUrl("href")
        SChapter(
            url = href.toHttpUrlOrNull()?.encodedPath ?: href,
            name = element.selectFirst("span")?.text() ?: element.text(),
            scanlators = scanlators,
        )
    }.reversed()

    // =============================== Pages ================================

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

    // =============================== Filters ==============================

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = fetchPage(baseUrl.toHttpUrl())
        val genres = document.select(".dropdown-mega .dropdown-menu a[href*=\"/category/\"]")
            .mapNotNull { a ->
                val name = a.text()
                val slug = a.absUrl("href")
                    .toHttpUrl()
                    .pathSegments
                    .filter { it.isNotBlank() }
                    .lastOrNull()
                    ?: return@mapNotNull null
                Genre(name, slug)
            }
            .distinctBy { it.slug }
            .sortedBy { it.name }

        return genres.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = parseGenreList(data)
        return FilterList(
            GenreFilter(genres),
            StatusFilter(),
            SortFilter(),
        )
    }
}
