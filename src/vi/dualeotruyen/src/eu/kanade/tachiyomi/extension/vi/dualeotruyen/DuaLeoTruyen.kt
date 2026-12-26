package eu.kanade.tachiyomi.extension.vi.dualeotruyen

import android.webkit.WebResourceResponse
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
import keiyoushi.utils.runWebView
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Source
abstract class DuaLeoTruyen : KeiSource() {
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(5)

    override suspend fun getPopularMangaList(page: Int): MangasPage = mangaListParse(client.get("$baseUrl/truyen-tranh-hot?page=$page", Fetch.DOCUMENT).asJsoup())

    override suspend fun getLatestMangaList(page: Int): MangasPage = mangaListParse(client.get("$baseUrl/truyen-moi-cap-nhat?page=$page", Fetch.DOCUMENT).asJsoup())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val url = "$baseUrl/tim-kiem".toHttpUrl().newBuilder()
                .addQueryParameter("key", query)
                .build()
            return mangaListParse(client.get(url, Fetch.DOCUMENT).asJsoup())
        }

        val genrePath = filters.firstInstanceOrNull<GenreFilter>()?.toUriPart()
        return if (genrePath != null) {
            mangaListParse(client.get("$baseUrl$genrePath?page=$page", Fetch.DOCUMENT).asJsoup())
        } else {
            getPopularMangaList(page)
        }
    }

    private fun mangaListParse(document: Document): MangasPage {
        val mangas = document.select(".box_list .li_truyen").map(::mangaFromElement)
        val hasNextPage = document.selectFirst(".pagination a.next") != null

        return MangasPage(mangas, hasNextPage)
    }

    private fun mangaFromElement(element: Element): SManga {
        val linkElement = element.selectFirst("a[href*=/truyen-tranh/]")!!
        val slug = linkElement.absUrl("href").toHttpUrl().pathSegments.getOrNull(1) ?: ""
        return SManga(
            url = slug,
            title = linkElement.selectFirst(".name")!!.text(),
            thumbnailUrl = linkElement.selectFirst(".img img")?.absUrl("data-src"),
        )
    }

    override fun getMangaUrl(manga: SManga): String {
        if (manga.url.startsWith("/")) return baseUrl + manga.url
        return "$baseUrl/truyen-tranh/${manga.url}"
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "truyen-tranh") return null

        val slug = url.pathSegments.getOrNull(1) ?: return null
        val document = client.get("$baseUrl/truyen-tranh/$slug", Fetch.DOCUMENT).asJsoup()
        return mangaDetailsParse(document, slug).apply { initialized = true }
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
                if (fetchDetails && document != null) mangaDetailsParse(document, manga.url) else manga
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

    private fun scanlatorsFrom(document: Document): List<String> = document.infoItem("Nhóm dịch")
        ?.split(",")
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        .orEmpty()

    private fun mangaDetailsParse(document: Document, url: String): SManga = SManga(
        url = url,
        title = document.selectFirst(".box_info_right h1")!!.text(),
    ).apply {
        altTitles = document.infoItem("Tên Khác")?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && !it.equals(title, ignoreCase = true) }
            .orEmpty()
        stats = SManga.Stats(
            views = document.infoItem("Lượt xem")?.parseCount(),
            followers = document.infoItem("Lượt theo dõi")?.parseCount(),
        )
        extraInfo = listOfNotNull(
            scanlatorsFrom(document).takeIf { it.isNotEmpty() }
                ?.let { SManga.ExtraInfo("Nhóm dịch", it) },
        )
        genres = document.select(".list-tag-story a")
            .map { it.text() }
            .filter { it.isNotEmpty() }
            .distinct()
        originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) }
        if (genres.any { it.equals("Hentai", ignoreCase = true) || it == "18+" }) {
            contentRating = SManga.ContentRating.Adults
        }
        description = MarkdownDescription.Builder()
            .description(document.selectFirst(".story-detail-info"))
            .build()
        status = parseStatus(document.infoItem("Tình trang"))
        thumbnailUrl = document.selectFirst(".box_info_left .img img")?.absUrl("src")
    }

    private fun Document.infoItem(label: String): String? = selectFirst(".info-item:containsOwn($label:)")
        ?.text()
        ?.substringAfter(':')

    private fun parseStatus(statusText: String?): SManga.Status {
        val normalized = statusText?.lowercase(Locale.ROOT)

        return when {
            normalized == null -> SManga.Status.UNKNOWN
            "hoàn thành" in normalized || "full" in normalized -> SManga.Status.COMPLETED
            "đang cập nhật" in normalized -> SManga.Status.ONGOING
            else -> SManga.Status.UNKNOWN
        }
    }

    private fun chapterListParse(document: Document, scanlators: List<String>): List<SChapter> = document
        .select(".chapter-item")
        .map { element ->
            val linkElement = element.selectFirst(".chap_name a")!!
            val chapterName = linkElement.text()
            val href = linkElement.absUrl("href").toHttpUrl()
            val mangaSlug = href.pathSegments.getOrNull(1) ?: ""
            val chapterSlug = href.pathSegments.drop(2).joinToString("/")
            SChapter(
                url = chapterSlug.ifEmpty { href.encodedPath },
                name = chapterName,
                number = chapterNumberRegex.find(chapterName)?.groupValues?.get(1)?.toDoubleOrNull() ?: Double.NaN,
                scanlators = scanlators,
                dateUpload = parseDate(element.selectFirst(".chap_update")?.text()),
                memo = buildJsonObject {
                    put("mangaSlug", mangaSlug)
                },
            )
        }

    override fun getChapterUrl(chapter: SChapter): String {
        if (chapter.url.startsWith("/")) return baseUrl + chapter.url
        val mangaSlug = chapter.memo["mangaSlug"]?.stringOrNull
        if (mangaSlug == null) return "$baseUrl/${chapter.url}"
        return "$baseUrl/truyen-tranh/$mangaSlug/${chapter.url}"
    }

    private val chapterNumberRegex = Regex("""(?i)chapter\s*([0-9]+(?:\.[0-9]+)?)""")

    private fun parseDate(dateStr: String?): Long {
        val text = dateStr?.lowercase(Locale.ROOT) ?: return 0L

        relativeDateRegex.find(text)?.let { match ->
            val amount = match.groupValues[1].toLongOrNull() ?: return@let
            val elapsed = when (match.groupValues[2]) {
                "giây" -> amount.seconds
                "phút" -> amount.minutes
                "giờ" -> amount.hours
                "ngày" -> amount.days
                "tuần" -> (amount * 7).days
                "tháng" -> (amount * 30).days
                "năm" -> (amount * 365).days
                else -> return@let
            }
            return (Clock.System.now() - elapsed).toEpochMilliseconds()
        }

        return dateFormat.tryParseDate(dateStr, dateZone)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val pages = capturePages(getChapterUrl(chapter))
        return pages.mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl) }
    }

    private suspend fun capturePages(chapterUrl: String): List<String> {
        val resultName = randomName()
        val siteHost = baseUrl.toHttpUrl().host
        val siteOrigin = chapterUrl.toHttpUrl().run { "$scheme://$host" }
        return runWebView<String>(timeout = 60.seconds) {
            val emptyResponse = WebResourceResponse("text/plain", "utf-8", "".byteInputStream())
            interceptRequest { request ->
                val requestUrl = request.url?.toString()?.toHttpUrlOrNull()
                    ?: return@interceptRequest emptyResponse
                val host = requestUrl.host
                val isImage = request.requestHeaders["Accept"]?.startsWith("image/") == true ||
                    IMAGE_EXTENSIONS.any { requestUrl.encodedPath.endsWith(it, ignoreCase = true) }
                val allowed = host == siteHost ||
                    host.endsWith(".$siteHost") ||
                    host.endsWith(".challenges.cloudflare.com") ||
                    isImage
                if (allowed) null else emptyResponse
            }

            injectAtDocumentStart(asset("dualeo_hook.js"), setOf(siteOrigin))

            val captureScript = """
                (function () {
                    const done = (value) => { window.$resultName = JSON.stringify(value); };
                    const parse = (payload) => {
                        try {
                            return JSON.parse(payload);
                        } catch (error) {
                            return { pages: [] };
                        }
                    };
                    try {
                        (${asset("dualeo_pages.js")})(
                            (payload) => done({ ok: true, payload: parse(payload) }),
                            (message) => done({ ok: false, error: String(message) }),
                        );
                    } catch (error) {
                        done({ ok: false, error: (error && error.message) || String(error) });
                    }
                })();
            """.trimIndent()

            val startScript = """
                (function () {
                    if (window.__duetStarted) return;
                    window.__duetStarted = true;
                    $captureScript
                })();
            """.trimIndent()

            val readyScript = """
                (function () {
                    if (window.__duetStarted) return 'started';
                    if (document.readyState === 'loading') return '';
                    let best = 0;
                    document.querySelectorAll('img, canvas').forEach((element) => {
                        const parent = element.parentElement;
                        if (!parent || parent === document.body || parent === document.documentElement) return;
                        const count = parent.querySelectorAll('img, canvas').length;
                        if (count > best) best = count;
                    });
                    return best >= 2 ? 'ready' : '';
                })();
            """.trimIndent()

            onPageFinished { evaluateJs(startScript) }

            loadUrl(chapterUrl)

            poll(interval = 300.milliseconds) {
                evaluateJs(readyScript) { value ->
                    if (value.contains("ready")) evaluateJs(startScript)
                }
            }

            poll(interval = 500.milliseconds) {
                evaluateJs("window.$resultName || ''") { value ->
                    if (value.isBlank()) return@evaluateJs
                    val text = value.parseAs<String>()
                    if (text.isBlank()) return@evaluateJs
                    resolve(text)
                }
            }
        }.let { payload ->
            val result = payload.parseAs<CaptureResult>()
            if (!result.ok) throw Exception(result.error ?: "capture failed")
            result.payload?.pages.orEmpty()
        }
    }

    private fun asset(name: String) = javaClass.getResource("/assets/$name")!!.readText()

    private fun randomName() = (1..(10..20).random())
        .map { (('a'..'z') + ('A'..'Z')).random() }
        .joinToString("")

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        .select(".main_menu .sub_menu a[href*=/the-loai/]")
        .mapNotNull { element ->
            val name = element.textOrNull() ?: return@mapNotNull null
            val path = element.absUrl("href").toHttpUrl().encodedPath
            GenreOption(name, path)
        }
        .distinctBy { it.uriPart }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<GenreOption>>())

    private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)
    private val dateZone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val relativeDateRegex = Regex("""(\d+)\s*(giây|phút|giờ|ngày|tuần|tháng|năm)""")

    @Serializable
    private class CaptureResult(
        val ok: Boolean = false,
        val payload: CapturePayload?,
        val error: String?,
    )

    @Serializable
    private class CapturePayload(
        val pages: List<String> = emptyList(),
    )

    private companion object {
        val IMAGE_EXTENSIONS = listOf(".webp", ".jpg", ".jpeg", ".png", ".gif", ".avif")
    }
}
