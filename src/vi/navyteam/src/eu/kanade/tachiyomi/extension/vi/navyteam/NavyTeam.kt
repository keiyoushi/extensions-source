package eu.kanade.tachiyomi.extension.vi.navyteam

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Source
abstract class NavyTeam : KeiSource() {
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        rateLimit(3)
    }

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = "$baseUrl/danh-sach-truyen/truyen-tranh".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select(".comic-item").mapNotNull { card ->
            val link = card.selectFirst("a[href*=/truyen/]") ?: return@mapNotNull null
            val title = card.selectFirst(".comic-title")?.text()?.takeIf(String::isNotBlank)
                ?: return@mapNotNull null
            val href = link.absUrl("href")

            SManga(
                url = href.toHttpUrlOrNull()?.encodedPath ?: href,
                title = title,
                thumbnailUrl = card.selectFirst(".comic-cover img")?.absUrl("src"),
            )
        }
        val hasNextPage = document.select(".pagination a, nav a")
            .any { link ->
                link.absUrl("href").toHttpUrl().queryParameter("page") == (page + 1).toString()
            }

        return MangasPage(mangas, hasNextPage)
    }

    // ============================== Latest ================================

    override val supportsLatest = false

    override suspend fun getLatestMangaList(page: Int): MangasPage = MangasPage(emptyList(), false)

    // ============================== Search ================================

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        if (page > 1 || query.isBlank()) return MangasPage(emptyList(), false)

        val url = "$baseUrl/api/search-story".toHttpUrl().newBuilder()
            .addQueryParameter("keyword", query)
            .build()
        val mangas = client.get(url, Fetch.XHR).parseAs<List<SearchResult>>().map(SearchResult::toSManga)
        return MangasPage(mangas, false)
    }

    // ============================== Details ===============================

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "truyen") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf(String::isNotBlank) ?: return null
        val mangaUrl = "/truyen/$slug"
        val document = client.get("$baseUrl$mangaUrl", Fetch.DOCUMENT).asJsoup()
        return parseMangaDetails(document, mangaUrl).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = if (fetchDetails || fetchChapters) {
            client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        } else {
            null
        }
        return SMangaUpdate(
            manga = {
                if (fetchDetails && document != null) parseMangaDetails(document, manga.url) else manga
            },
            chapters = {
                if (fetchChapters && document != null) {
                    parseChapterList(document, scanlatorsFrom(document))
                } else {
                    chapters
                }
            },
        )
    }

    private fun scanlatorsFrom(document: Document): List<String> = document.findValue("Nhóm dịch")
        ?.split(",")
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        .orEmpty()
        .distinct()

    private fun parseMangaDetails(document: Document, mangaUrl: String): SManga {
        val genres = document.selectFirst(".tags")?.select("a[href*=/the-loai/]")
            .orEmpty()
            .map { it.text().removePrefix("#").trim() }
            .filter(String::isNotBlank)
            .distinct()
        return SManga(
            url = mangaUrl,
            title = document.selectFirst(".info-title h2")!!.text(),
            thumbnailUrl = document.selectFirst(".info-cover img")?.absUrl("src"),
            author = document.findValue("Tác giả"),
            status = when (document.findValue("Tình trạng")?.lowercase()) {
                "ongoing" -> SManga.Status.ONGOING
                "completed" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            genres = genres,
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = if (genres.any { it in adultTags }) SManga.ContentRating.Adults else null,
            description = MarkdownDescription.Builder()
                .description(document.selectFirst(".pop-description, .description, .story-description")?.text())
                .build(),
            stats = SManga.Stats(views = document.findValue("Lượt xem")?.parseCount()),
            extraInfo = listOfNotNull(
                scanlatorsFrom(document).takeIf { it.isNotEmpty() }
                    ?.let { SManga.ExtraInfo("Nhóm dịch", it) },
            ),
        )
    }

    private val adultTags = setOf("18+", "Adult", "Smut", "Hentai", "NSFW")

    private fun Document.findValue(label: String): String? = select(".info-row")
        .firstOrNull { it.selectFirst(".info-label")?.text() == label }
        ?.selectFirst(".info-value")
        ?.text()
        ?.takeIf(String::isNotBlank)

    private fun parseChapterList(document: Document, scanlators: List<String>): List<SChapter> = document
        .select(".episode-title a[href*=/truyen/][href*=/chap-]")
        .map { link ->
            val href = link.absUrl("href")
            val name = link.selectFirst("h3")!!.text()
            SChapter(
                url = href.toHttpUrlOrNull()?.encodedPath ?: href,
                name = name,
                number = chapterNumberRegex.find(name)?.groupValues?.get(1)?.toDoubleOrNull() ?: Double.NaN,
                scanlators = scanlators,
                dateUpload = parseChapterDate(link.selectFirst(".chapter-date")?.text()),
            )
        }

    private val chapterNumberRegex = Regex("""(?i)(?:chap|chương|chuong|chapter)\s*([0-9]+(?:\.[0-9]+)?)""")

    override fun getMangaUrl(manga: SManga): String = "$baseUrl${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl${chapter.url}"

    // =============================== Pages ================================

    override suspend fun getPageList(chapter: SChapter): List<Page> = client
        .get(getChapterUrl(chapter), Fetch.DOCUMENT)
        .asJsoup()
        .select("img.manga-img")
        .mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("src")) }

    private fun parseChapterDate(dateStr: String?): Long {
        if (dateStr.isNullOrBlank()) return 0L

        val normalized = dateStr.lowercase()
        if ("hôm nay" in normalized || "vừa" in normalized) {
            return Clock.System.now().toEpochMilliseconds()
        }
        if ("hôm qua" in normalized) {
            return (Clock.System.now() - 1.days).toEpochMilliseconds()
        }

        val number = numberRegex.find(normalized)?.value?.toIntOrNull()
            ?: return dateFormat.tryParseDate(dateStr, siteZone)
        val duration = when {
            "giây" in normalized -> number.seconds
            "phút" in normalized -> number.minutes
            "giờ" in normalized -> number.hours
            "ngày" in normalized -> number.days
            "tuần" in normalized -> (number * 7).days
            "tháng" in normalized -> (number * 30).days
            "năm" in normalized -> (number * 365).days
            else -> return dateFormat.tryParseDate(dateStr, siteZone)
        }
        return (Clock.System.now() - duration).toEpochMilliseconds()
    }

    private val numberRegex = Regex("""\d+""")
    private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)
    private val siteZone = ZoneId.of("Asia/Ho_Chi_Minh")

    @Serializable
    private class SearchResult(
        private val slug: String,
        private val title: String,
        private val cover: String,
    ) {
        fun toSManga() = SManga(
            url = "/truyen/$slug",
            title = title,
            thumbnailUrl = cover,
        )
    }
}
