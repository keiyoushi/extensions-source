package eu.kanade.tachiyomi.extension.vi.hentaivnx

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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Source
abstract class HentaiVNx : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(
        page,
        "",
        FilterList(SortByList(1)),
    )

    // ============================== Latest ===============================

    override suspend fun getLatestMangaList(page: Int): MangasPage = mangaListParse(client.get("$baseUrl/?page=$page", Fetch.DOCUMENT).asJsoup())

    // ============================== Search ===============================

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) {
                addPathSegments("tim-truyen")
                addQueryParameter("keyword", query)
            } else {
                addPathSegment("tim-truyen-nang-cao")
                filters.forEach { filter ->
                    when (filter) {
                        is GenreFilter -> filter.state.forEach { genre ->
                            when (genre.state) {
                                Filter.TriState.STATE_INCLUDE -> addQueryParameter("genres", genre.genre)
                                Filter.TriState.STATE_EXCLUDE -> addQueryParameter("notgenres", genre.genre)
                            }
                        }

                        is ChapterCountList -> addQueryParameter("minchapter", filter.values[filter.state].genre)

                        is SortByList -> addQueryParameter("sort", filter.values[filter.state].genre)

                        is TextField -> addQueryParameter("contain", filter.state)

                        else -> {}
                    }
                }
            }
            addQueryParameter("page", page.toString())
        }.build()

        return mangaListParse(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val siteUrl = baseUrl.toHttpUrl()
        if ((url.host != siteUrl.host && url.host !in SITE_HOSTS) || url.pathSegments.firstOrNull() != "truyen-hentai") {
            return null
        }

        val mangaPath = if (url.pathSegments.size == 2) {
            url.encodedPath
        } else {
            client.get(siteUrl.newBuilder().encodedPath(url.encodedPath).build(), Fetch.DOCUMENT).asJsoup()
                .selectFirst("a.itemcrumb[href*=/truyen-hentai/]")
                ?.absUrl("href")
                ?.toHttpUrlOrNull()
                ?.encodedPath
                ?: return null
        }

        val document = client.get("$baseUrl$mangaPath", Fetch.DOCUMENT).asJsoup()
        return mangaDetailsParse(document, mangaPath).apply { initialized = true }
    }

    // ============================== Filters ===============================

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/tim-truyen-nang-cao", Fetch.DOCUMENT).asJsoup()
        .select(".genre-item")
        .mapNotNull { element ->
            val name = element.attr("title").ifEmpty { element.text() }
                .takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val id = element.selectFirst(".icon-checkbox[data-id]")
                ?.attr("data-id")
                ?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            GenreOption(name, id)
        }
        .distinctBy { it.id }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<GenreOption>>())

    // ============================== Lists =================================

    private fun mangaListParse(document: Document): MangasPage {
        val mangas = document.select(".items .item").mapNotNull { element ->
            val linkElement = element.selectFirst("h3 a")
                ?: element.selectFirst("a.jtip")
                ?: element.selectFirst(".image a")!!
            SManga(
                url = linkElement.absUrl("href").toHttpUrlOrNull()?.encodedPath ?: return@mapNotNull null,
                title = linkElement.attr("title").ifEmpty { linkElement.text() },
                thumbnailUrl = element.selectFirst("img")?.let(::imageElement),
            )
        }

        val hasNextPage = document.selectFirst("ul.pagination li:last-child:not(.disabled) a") != null
        return MangasPage(mangas, hasNextPage)
    }

    // ============================== Details ===============================

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = if (fetchDetails || fetchChapters) {
            client.get("$baseUrl${manga.url}", Fetch.DOCUMENT).asJsoup()
        } else {
            null
        }
        return SMangaUpdate(
            manga = {
                if (fetchDetails && document != null) mangaDetailsParse(document, manga.url) else manga
            },
            chapters = {
                if (fetchChapters && document != null) chapterListParse(document) else chapters
            },
        )
    }

    private fun mangaDetailsParse(document: Document, url: String): SManga {
        val genres = document.select("li.kind .col-xs-8 a").map { it.text() }
            .filter { it.isNotEmpty() }
            .distinct()
        val ratingText = document.select("div.mrb10")
            .firstOrNull { it.text().contains("Xếp hạng:") }
            ?.text()
            .orEmpty()
        val rating = ratingRegex.find(ratingText)?.groupValues?.let { values ->
            SManga.Rating.of(values[1].replace(',', '.').toDoubleOrNull(), 5, values[2].parseCount())
        }
        val statusText = document.selectFirst("li.status .col-xs-8")?.text()?.lowercase()
        return SManga(
            url = url,
            title = document.selectFirst("h1.title-detail")!!.text(),
            thumbnailUrl = document.selectFirst(".detail-info .col-image img")?.let(::imageElement),
            author = document.selectFirst("li.author .col-xs-8")?.text(),
            description = document.select(".detail-content").joinToString { it.wholeText().trim() },
            genres = genres,
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = SManga.ContentRating.Adults,
            status = when {
                statusText == null -> SManga.Status.UNKNOWN
                "đang tiến hành" in statusText -> SManga.Status.ONGOING
                "hoàn thành" in statusText -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            rating = rating,
            stats = SManga.Stats(
                views = document.selectFirst("li.row:has(p.name:contains(Lượt xem)) p.col-xs-8")?.text()?.parseCount(),
                followers = document.selectFirst(".follow span b")?.text()?.parseCount(),
            ),
        )
    }

    // ============================== Chapters ===============================

    private fun chapterListParse(document: Document): List<SChapter> = document.select("#nt_listchapter.list-chapter ul li.row").mapNotNull { element ->
        val link = element.selectFirst("div.chapter a") ?: return@mapNotNull null
        val chapterName = link.text()
        SChapter(
            url = link.absUrl("href").toHttpUrlOrNull()?.encodedPath ?: return@mapNotNull null,
            name = chapterName,
            number = chapterNumberRegex.find(chapterName)?.groupValues?.get(1)?.toDoubleOrNull() ?: Double.NaN,
            dateUpload = element.selectFirst("div.col-xs-4")?.text().toDate(),
        )
    }

    private val chapterNumberRegex = Regex("""(?i)(?:chap|chương|chuong|chapter)\s*([0-9]+(?:\.[0-9]+)?)""")
    private val ratingRegex = Regex("""Xếp hạng:\s*([0-9]+(?:[.,][0-9]+)?)\s*/\s*5\s*-\s*([0-9.,]+)""")

    private fun String?.toDate(): Long {
        this ?: return 0L
        if (!contains("trước", ignoreCase = true)) return 0L

        for ((pattern, toDuration) in relativeDatePatterns) {
            pattern.find(this)?.groupValues?.get(1)?.toIntOrNull()?.let { number ->
                return (Clock.System.now() - toDuration(number)).toEpochMilliseconds()
            }
        }
        return 0L
    }

    // ============================== Pages ===============================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get("$baseUrl${chapter.url}", Fetch.DOCUMENT).asJsoup()
        val images = document.select(".reading-detail img, .page-chapter img")
            .ifEmpty { document.select(".chapter-content img") }

        return images.mapIndexed { index, element ->
            Page(index, imageUrl = imageElement(element))
        }
    }

    private fun imageElement(element: Element): String? {
        val rawUrl = when {
            element.hasAttr("data-original") -> element.attr("abs:data-original")
            element.hasAttr("data-src") -> element.attr("abs:data-src")
            else -> element.attr("abs:src")
        }
        return normalizeImageUrl(rawUrl)
    }

    private fun normalizeImageUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val parsedUrl = url.toHttpUrlOrNull() ?: return url

        return if (
            parsedUrl.host == "external-content.duckduckgo.com" &&
            parsedUrl.encodedPath == "/iu/"
        ) {
            parsedUrl.queryParameter("u")?.takeIf { it.isNotBlank() } ?: url
        } else {
            url
        }
    }

    private val relativeDatePatterns: List<Pair<Regex, (Int) -> Duration>> = listOf(
        Regex("""(\d+)\s*giờ""", RegexOption.IGNORE_CASE) to { it.hours },
        Regex("""(\d+)\s*ngày""", RegexOption.IGNORE_CASE) to { it.days },
        Regex("""(\d+)\s*tuần""", RegexOption.IGNORE_CASE) to { (it * 7).days },
        Regex("""(\d+)\s*tháng""", RegexOption.IGNORE_CASE) to { (it * 30).days },
        Regex("""(\d+)\s*năm""", RegexOption.IGNORE_CASE) to { (it * 365).days },
        Regex("""(\d+)\s*phút""", RegexOption.IGNORE_CASE) to { it.minutes },
        Regex("""(\d+)\s*giây""", RegexOption.IGNORE_CASE) to { it.seconds },
    )

    companion object {
        // The site serves the same pages on both domains, so their links open with the chosen base URL
        private val SITE_HOSTS = setOf("www.hentaivnx.com", "hentaivnx.com", "www.hentaivn.college", "hentaivn.college")
    }
}
