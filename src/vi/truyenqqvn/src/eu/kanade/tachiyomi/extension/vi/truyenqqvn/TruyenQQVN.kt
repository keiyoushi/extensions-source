package eu.kanade.tachiyomi.extension.vi.truyenqqvn

import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Source
abstract class TruyenQQVN : KeiSource() {
    override fun OkHttpClient.Builder.configureClient() = rateLimit(2, 1.seconds)

    override suspend fun getPopularMangaList(page: Int): MangasPage = parseMangaPage(client.get(listUrl("/truyen-hot", page), Fetch.DOCUMENT))

    private fun listUrl(path: String, page: Int): HttpUrl = "$baseUrl$path".toHttpUrl().newBuilder()
        .apply { if (page > 1) addQueryParameter("page", page.toString()) }
        .build()

    private fun parseMangaPage(response: Response): MangasPage {
        val document = response.asJsoup()

        val entries = document.select(".inner .item").map { element ->
            val anchor = element.selectFirst(".info h3 a")!!
            SManga(
                url = anchor.absUrl("href").toStoredPath(),
                title = anchor.text(),
                thumbnailUrl = element.selectFirst(".cover img")?.absUrl("src"),
            )
        }

        val nextPage = (response.request.url.queryParameter("page")?.toIntOrNull() ?: 1) + 1
        val hasNextPage = document.select(".pagination a").any { link ->
            link.absUrl("href").toHttpUrlOrNull()?.queryParameter("page")?.toIntOrNull() == nextPage
        }

        return MangasPage(entries, hasNextPage)
    }

    private fun String.toStoredPath(): String = toHttpUrlOrNull()?.let { it.pathSegments.joinToString("/", prefix = "/") } ?: this

    override suspend fun getLatestMangaList(page: Int): MangasPage = parseMangaPage(client.get(listUrl("/truyen-moi", page), Fetch.DOCUMENT))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = if (query.isNotBlank()) {
            "$baseUrl/tim-kiem".toHttpUrl().newBuilder()
                .addQueryParameter("s", query)
                .apply { if (page > 1) addQueryParameter("page", page.toString()) }
                .build()
        } else {
            val genre = filters.firstInstanceOrNull<GenreFilter>()?.selected?.takeIf { it.isNotEmpty() }
            val path = genre?.let { "/the-loai/$it" }
                ?: filters.firstInstanceOrNull<ListFilter>()?.selected
                ?: "/truyen-hot"
            listUrl(path, page)
        }

        return parseMangaPage(client.get(url, Fetch.DOCUMENT))
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null

        // Series live at /<slug> and their chapters at /<slug>/chapter-<n>; both resolve to the series.
        val segments = url.pathSegments.filter { it.isNotEmpty() }
        if (segments.size > 2) return null

        val slug = segments.firstOrNull()?.takeIf { it !in RESERVED_PATHS } ?: return null
        val path = "/$slug"

        val document = client.get("$baseUrl$path", Fetch.DOCUMENT).asJsoup()
        return parseMangaDetails(document, path).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        return SMangaUpdate(
            manga = parseMangaDetails(document, manga.url, manga.memo),
            chapters = parseChapterList(document),
        )
    }

    private fun parseMangaDetails(
        document: Document,
        mangaUrl: String,
        memo: JsonObject = JsonObject(emptyMap()),
    ): SManga {
        val title = document.selectFirst("h1[itemprop=name]")!!.text()
        val genres = document.select(".book-meta a[href*=/the-loai/]").map { it.text() }
            .filter { it.isNotEmpty() }
            .distinct()

        return SManga(
            url = mangaUrl,
            title = title,
            altTitles = document.metaResult("Tên khác")?.text().orEmpty()
                .split(';', ',')
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals(title, ignoreCase = true) }
                .distinct(),
            thumbnailUrl = document.selectFirst(".book-info .poster img")?.absUrl("src"),
            // The site writes this placeholder into the author field when it has no real value.
            author = document.metaResult("Tác giả")?.text()?.takeIf { it.isNotEmpty() && it != "Đang cập nhật" },
            status = when (document.selectFirst(".label-status")?.text()?.lowercase()) {
                "đang ra" -> SManga.Status.ONGOING
                "hoàn thành" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("[itemprop=description]")?.text())
                .build(),
            genres = genres,
            stats = SManga.Stats(views = document.metaResult("Lượt view")?.text()?.parseCount()),
            extraInfo = listOfNotNull(
                document.metaResult("Cập nhật cuối")?.text()?.takeIf { it.isNotBlank() }
                    ?.let { SManga.ExtraInfo("Cập nhật cuối", it) },
            ),
            memo = memo,
        )
    }

    private fun Document.metaResult(label: String): Element? = select(".book-meta .line")
        .firstOrNull { it.selectFirst(".title")?.text()?.startsWith(label) == true }
        ?.selectFirst(".result")

    private fun parseChapterList(document: Document): List<SChapter> = document.select(".reading-list .item").map { element ->
        val anchor = element.selectFirst("a")!!
        SChapter(
            url = anchor.absUrl("href").toStoredPath(),
            name = anchor.text(),
            dateUpload = parseChapterDate(element.selectFirst(".item-time")?.text()),
        )
    }

    // Recent chapters carry a relative label ("2 giờ trước"), older ones a plain dd/MM/yyyy date.
    private fun parseChapterDate(date: String?): Long {
        val text = date?.lowercase() ?: return 0L

        if (text.contains("hôm qua")) {
            return Clock.System.now().toEpochMilliseconds() - 1.days.inWholeMilliseconds
        }

        relativeDateRegex.find(text)?.let { match ->
            val amount = match.groupValues[1].toLong()
            val elapsed = when (match.groupValues[2]) {
                "giây" -> amount.seconds
                "phút" -> amount.minutes
                "giờ" -> amount.hours
                "ngày" -> amount.days
                "tuần" -> (amount * 7).days
                "tháng" -> (amount * 30).days
                else -> (amount * 365).days
            }

            return Clock.System.now().toEpochMilliseconds() - elapsed.inWholeMilliseconds
        }

        return dateFormat.tryParseDate(text, TIME_ZONE)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val images = document.select("img.lazy[data-src]")

        // Some series hide their chapters behind a Google sign-in. The session cookie set by
        // logging in through WebView is shared with this client, so that is the way through.
        if (images.isEmpty() && document.selectFirst("a[href*=/account/google]") != null) {
            throw Exception("Truyện này yêu cầu đăng nhập. Mở WebView, đăng nhập bằng Google rồi thử lại.")
        }

        return images.mapIndexed { index, element ->
            Page(index, imageUrl = element.absUrl("data-src"))
        }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        .select("a[href*=/the-loai/]")
        .mapNotNull { element ->
            val slug = element.absUrl("href").toHttpUrlOrNull()
                ?.pathSegments?.getOrNull(1)
                ?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val name = element.text().takeIf { it.isNotEmpty() } ?: return@mapNotNull null

            Genre(name, slug)
        }
        .distinctBy { it.slug }
        .sortedBy { it.name }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<Genre>>().orEmpty()

        return FilterList(
            buildList {
                add(Filter.Header("Bộ lọc bị bỏ qua khi tìm kiếm bằng tên"))
                add(ListFilter())
                if (genres.isNotEmpty()) {
                    add(GenreFilter(genres))
                }
            },
        )
    }

    companion object {
        private val RESERVED_PATHS = setOf("tim-kiem", "truyen-hot", "truyen-moi", "truyen-full", "the-loai")
        private val TIME_ZONE: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
        private val dateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)
        private val relativeDateRegex = Regex("""(\d+)\s*(giây|phút|giờ|ngày|tuần|tháng|năm)""")
    }
}
