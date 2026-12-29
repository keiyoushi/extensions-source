package eu.kanade.tachiyomi.extension.vi.truyenqq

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
import keiyoushi.utils.parseCount
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

@Source
abstract class TruyenQQ : KeiSource() {
    override fun OkHttpClient.Builder.configureClient() = apply {
        rateLimit(1, 2.seconds) { it.host == baseUrl.toHttpUrl().host }
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = "$baseUrl/truyen-yeu-thich" + if (page > 1) "/trang-$page" else ""

        return parseMangaPage(client.get(url, Fetch.DOCUMENT))
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = "$baseUrl/truyen-moi-cap-nhat" + if (page > 1) "/trang-$page" else ""

        return parseMangaPage(client.get(url, Fetch.DOCUMENT))
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val endpoint = if (query.isNotBlank()) "tim-kiem" else "tim-kiem-nang-cao"
        val url = ("$baseUrl/$endpoint" + if (page > 1) "/trang-$page" else "").toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) {
                addQueryParameter("q", query)
            } else {
                filters.forEach { filter ->
                    when (filter) {
                        is CountryFilter -> addQueryParameter("country", filter.values[filter.state].id)
                        is StatusFilter -> addQueryParameter("status", filter.values[filter.state].id)
                        is ChapterCountFilter -> addQueryParameter("minchapter", filter.values[filter.state].id)
                        is SortByFilter -> filter.state?.let {
                            addQueryParameter("sort", (it.index * 2 + (if (it.ascending) 1 else 0)).toString())
                        }
                        is GenreList -> {
                            addQueryParameter(
                                "category",
                                filter.state.asSequence()
                                    .filter { it.state == Filter.TriState.STATE_INCLUDE }
                                    .joinToString(",") { it.id },
                            )
                            addQueryParameter(
                                "notcategory",
                                filter.state.asSequence()
                                    .filter { it.state == Filter.TriState.STATE_EXCLUDE }
                                    .joinToString(",") { it.id },
                            )
                        }
                        else -> {}
                    }
                }
            }
        }.build()

        return parseMangaPage(client.get(url, Fetch.DOCUMENT))
    }

    private fun parseMangaPage(response: Response): MangasPage {
        val document = response.asJsoup()
        val manga = document.select("ul.grid > li").map { element ->
            val anchor = element.selectFirst(".book_info .qtip a")!!
            SManga(
                url = anchor.absUrl("href").toStoredPath(),
                title = anchor.text(),
                thumbnailUrl = element.selectFirst(".book_avatar img")?.absUrl("src"),
            )
        }
        val hasNextPage = document.selectFirst(".page_redirect > a:nth-last-child(2) > p:not(.active)") != null
        return MangasPage(manga, hasNextPage)
    }

    private fun String.toStoredPath(): String = toHttpUrlOrNull()?.let { it.pathSegments.joinToString("/", prefix = "/") } ?: this

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "truyen-tranh") return null

        val slug = url.pathSegments.getOrNull(1)?.takeIf { url.pathSegments.size == 2 } ?: return null
        val mangaSlug = chapterSlugRegex.matchEntire(slug)?.groupValues?.get(1)
            ?: slug.takeIf { mangaSlugRegex.matches(it) }
            ?: return null
        val mangaPath = "/truyen-tranh/$mangaSlug"

        val document = client.get("$baseUrl$mangaPath", Fetch.DOCUMENT).asJsoup()
        return parseMangaDetails(document, mangaPath).apply { initialized = true }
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
            chapters = parseChapterList(document, scanlatorsFrom(document)),
        )
    }

    private fun scanlatorsFrom(document: Document): List<String> = infoValue(document, "Nhóm dịch")
        ?.split(",")
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        .orEmpty()
        .distinct()

    private fun infoValue(document: Document, label: String): String? = document.select(".list-info li")
        .firstOrNull { it.selectFirst("p.name")?.text() == label }
        ?.selectFirst("p:not(.name)")
        ?.text()
        ?.takeIf { it.isNotEmpty() }

    private fun parseMangaDetails(
        document: Document,
        mangaUrl: String,
        memo: JsonObject = JsonObject(emptyMap()),
    ): SManga {
        val info = document.selectFirst(".list-info")!!
        val title = document.select("h1").text()
        val genres = document.select(".list01 li").map { it.text() }
            .filter { it.isNotEmpty() }
            .distinct()

        return SManga(
            url = mangaUrl,
            title = title,
            altTitles = info.selectFirst("li.othername .other-name")?.text().orEmpty()
                .split(';', ',')
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals(title, ignoreCase = true) }
                .distinct(),
            thumbnailUrl = document.selectFirst("img[itemprop=image]")?.absUrl("src"),
            author = info.select(".org").joinToString { it.text() },
            status = parseStatus(info.select(".status > p:last-child").text()),
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = when (infoValue(document, "Độ tuổi")) {
                "18+", "19+" -> SManga.ContentRating.Adults
                "16+", "13+" -> SManga.ContentRating.Teen
                "All" -> SManga.ContentRating.Everyone
                else -> null
            },
            description = MarkdownDescription.Builder()
                .description(
                    document.select(".story-detail-info")
                        .joinToString("\n\n") { container ->
                            val blocks = container.select("p")
                            if (blocks.isNotEmpty()) blocks.joinToString("\n\n") { it.wholeText().trim() } else container.wholeText().trim()
                        },
                )
                .build(),
            genres = genres,
            stats = SManga.Stats(
                views = infoValue(document, "Lượt xem")?.parseCount(),
                likes = infoValue(document, "Lượt thích")?.parseCount(),
                followers = infoValue(document, "Lượt theo dõi")?.parseCount(),
            ),
            extraInfo = listOfNotNull(
                scanlatorsFrom(document).takeIf { it.isNotEmpty() }
                    ?.let { SManga.ExtraInfo("Nhóm dịch", it) },
                infoValue(document, "Ngày tạo")?.let { SManga.ExtraInfo("Ngày tạo", it) },
                infoValue(document, "Tổng số chap")?.let { SManga.ExtraInfo("Tổng số chap", it) },
            ),
            memo = memo,
        )
    }

    private fun parseStatus(status: String?): SManga.Status {
        val normalized = status?.lowercase() ?: return SManga.Status.UNKNOWN
        return when {
            "đang tiến hành" in normalized || "đang cập nhật" in normalized || "đang ra" in normalized -> SManga.Status.ONGOING
            "hoàn thành" in normalized || "đã hoàn thành" in normalized -> SManga.Status.COMPLETED
            "tạm ngưng" in normalized || "tạm hoãn" in normalized -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
    }

    private fun parseChapterList(document: Document, scanlators: List<String> = emptyList()): List<SChapter> = document.select("div.works-chapter-list div.works-chapter-item").map { element ->
        val chapterName = element.select("a").text()
        SChapter(
            url = element.selectFirst("a")!!.absUrl("href").toStoredPath(),
            name = chapterName,
            scanlators = scanlators,
            dateUpload = dateFormat.tryParseDate(element.select(".time-chap").text(), dateZone),
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val cacheControl = CacheControl.FORCE_NETWORK
        client.get(getChapterUrl(chapter), Fetch.DOCUMENT, cacheControl).use { response ->
            return response.asJsoup()
                .select(".page-chapter img:not([src*='stress.gif'])")
                .mapIndexed { idx, it ->
                    Page(idx, imageUrl = it.absUrl("src"))
                }
        }
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        Filter.Header("Không dùng chung với tìm kiếm bằng tên"),
        CountryFilter(),
        StatusFilter(),
        ChapterCountFilter(),
        SortByFilter(),
        GenreList(getGenreList()),
    )

    private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)
    private val dateZone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val mangaSlugRegex = Regex(""".+-\d+""")
    private val chapterSlugRegex = Regex("""(.+-\d+)-chap-.+""")
}
