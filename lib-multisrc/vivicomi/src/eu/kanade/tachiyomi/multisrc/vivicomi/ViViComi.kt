package eu.kanade.tachiyomi.multisrc.vivicomi

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.selectLast
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

abstract class ViViComi : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3).addInterceptor(::imageFallback)

    // Some chapters are still on hosts that are losing their images, which the reader looks for on the current one
    private fun imageFallback(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (response.isSuccessful || request.url.host !in OLD_IMAGE_HOSTS) return response
        response.close()
        return chain.proceed(request.newBuilder().url(request.url.newBuilder().host("imgx.online").build()).build())
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchMangaList("danh-sach/xem-nhieu", page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = fetchMangaList("danh-sach/truyen-moi-cap-nhat", page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) return fetchMangaList("tim-kiem-nang-cao", page, query.trim())
        return fetchMangaList(filters.filterIsInstance<PathFilter>().firstNotNullOf { it.path }, page)
    }

    private suspend fun fetchMangaList(path: String, page: Int, query: String? = null): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().addPathSegments(path).apply {
            if (query != null) addQueryParameter("keyword", query)
            addQueryParameter("page", page.toString())
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return MangasPage(
            mangas = document.select(".comic-list .comic-item").map(::mangaFromElement),
            hasNextPage = document.selectFirst("ul.pager li.next:not(.disabled)") != null,
        )
    }

    private fun mangaFromElement(element: Element): SManga = SManga(
        url = storedUrl(element.selectFirst("a")!!.absUrl("href").toHttpUrl().pathSegments[0]),
        title = element.selectFirst("h3.comic-title")!!.text(),
        thumbnailUrl = element.selectFirst("img")?.let(::coverUrl),
    )

    // Covers given on a dead host are on the site too, or carry the address they were copied from
    private fun coverUrl(image: Element): String? = image.attrOrNull("data-src")?.substringAfter("/storage/")
        ?.let { if (it.startsWith("http")) it else "$baseUrl/storage/$it" }

    /** The address a series is saved under, [getMangaUrl] has to be able to open it. */
    protected open fun storedUrl(slug: String): String = "/$slug"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        // A site can number its domain and change the number
        if (url.host.filterNot(Char::isDigit) != baseUrl.toHttpUrl().host.filterNot(Char::isDigit)) return null
        val slug = SERIES_PATH.matchEntire(url.encodedPath)?.groupValues?.get(1) ?: return null
        val document = client.get("$baseUrl/$slug", Fetch.DOCUMENT).asJsoup()
        if (document.selectFirst(".comic-info") == null) return null
        // "/random" opens a series at its own address
        return parseDetails(storedUrl(document.location().toHttpUrl().pathSegments[0]), document).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = parseDetails(manga.url, document),
            chapters = document.select("tr:has(a.text-capitalize)").map(::chapterFromElement),
        )
    }

    private fun parseDetails(url: String, document: Document): SManga {
        val info = document.selectFirst(".comic-info")!!
        val genres = info.select(".tags a").eachText()
        return SManga(
            url = url,
            title = document.selectFirst(".info-title")!!.text(),
            altTitles = info.selectFirst("strong:contains(Tên khác) + span")?.text().orEmpty().split(';')
                .map { it.trim().removeSurrounding("(", ")") }
                .filterNot(::isPlaceholder),
            thumbnailUrl = document.selectFirst(".comic-intro img.img-thumbnail")?.let(::coverUrl),
            author = info.select("a[href*=/tac-gia/]").eachText().filterNot(::isPlaceholder).joinToString().ifEmpty { null },
            status = when (info.selectFirst(".comic-stt")?.text()) {
                "Đang tiến hành" -> SManga.Status.ONGOING
                "Đã hoàn thành" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = genres.firstNotNullOfOrNull(::comicTypeLanguage),
            contentRating = when {
                ADULT_TAGS.any { it in genres } -> SManga.ContentRating.Adults
                "16+" in genres -> SManga.ContentRating.Mature
                "15+" in genres -> SManga.ContentRating.Teen
                else -> null
            },
            rating = info.selectFirst("#vote-desc")?.text()?.let(RATING_REGEX::find)?.destructured?.let { (value, votes) ->
                SManga.Rating.of(value.toDouble(), max = 10, votes = votes.toInt())
            },
            description = MarkdownDescription.Builder().description(parseSummary(document)).build(),
            genres = genres,
            extraInfo = listOf(
                SManga.ExtraInfo("Nhóm dịch", info.select("a[href*=/nhom-dich/]").eachText().filterNot(::isPlaceholder)),
            ),
            stats = SManga.Stats(
                views = info.selectFirst("strong:contains(Tổng lượt đọc) + span")?.text()?.parseCount(),
                followers = document.selectFirst(".follow-number")?.text()?.parseCount(),
            ),
        )
    }

    private fun isPlaceholder(text: String) = text.lowercase() in PLACEHOLDERS

    /** None by default: the engine only writes a paragraph about the site itself, the same for every series. */
    protected open fun parseSummary(document: Document): String? = null

    private fun chapterFromElement(row: Element): SChapter {
        val link = row.selectFirst("a.text-capitalize")!!
        return SChapter(
            url = getUrlWithoutDomain(link.absUrl("href")),
            // "<title> [...] - Chap <label>", and the label can repeat the title or the word
            name = link.selectFirst("span")!!.text().substringAfterLast("\u2013 ").replace("Chap Chap", "Chap"),
            dateUpload = DATE_FORMAT.tryParseDate(row.selectLast("td")?.text()),
        )
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select(".comic-item")
        .map(::mangaFromElement)

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("img[data-chapter-page]")
        .mapIndexed { index, image ->
            Page(index, imageUrl = image.absUrl(if (image.hasAttr("data-src")) "data-src" else "src"))
        }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/the-loai", Fetch.DOCUMENT).asJsoup()
        .select("li a:has(> small)")
        .associate { it.selectFirst("span")!!.text() to it.attr("href").substringAfterLast('/') }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull(
            Filter.Header("Tìm theo tên sẽ bỏ qua các bộ lọc"),
            Filter.Header("Chọn thể loại sẽ bỏ qua danh sách"),
            data?.parseAs<Map<String, String>>()?.let(::GenreFilter),
            ListFilter(),
        ),
    )

    companion object {
        private val OLD_IMAGE_HOSTS = setOf("imgvip.site", "anhtruyen.site", "imgmoi.store")
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT).withZone(ZoneId.of("Asia/Ho_Chi_Minh"))
        private val SERIES_PATH = Regex("""/([^/]+)(?:/|/chuong-[^/]+)?""")

        // "9.3 (93%) · 3 đánh giá", and 10 for a series nobody rated
        private val RATING_REGEX = Regex("""^([\d.]+) .* ([1-9]\d*) đánh giá""")
        private val ADULT_TAGS = setOf("18+", "19+", "21+")
        private val PLACEHOLDERS = setOf("", "đang cập nhật", "chưa cập nhật", "không có")
    }
}
