package eu.kanade.tachiyomi.extension.vi.vihentai

import android.content.SharedPreferences
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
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
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.IOException
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class ViHentai :
    KeiSource(),
    ConfigurableSource {
    private val preferences: SharedPreferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor { chain ->
            val request = chain.request()
            val response = chain.proceed(request)

            if (request.url.host != baseUrl.toHttpUrl().host) return@addInterceptor response
            val contentType = response.body.contentType()
            val isHtml = contentType?.let {
                (it.type == "text" && it.subtype == "html") || it.subtype == "xhtml+xml"
            } == true
            if (!isHtml) return@addInterceptor response

            val body = response.peekBody(Long.MAX_VALUE).string()
            if (!body.contains("wire:initial-data") || !body.contains("enter-secret")) {
                return@addInterceptor response
            }

            response.close()
            submitConfiguredPassword(chain, request, body)
            chain.proceed(request)
        }
        rateLimit(5)
    }

    private fun submitConfiguredPassword(chain: Interceptor.Chain, pageRequest: Request, html: String) {
        val wireDataStr = wireInitialDataRegex.find(html)?.groupValues?.get(1)
            ?.let { Parser.unescapeEntities(it, true) }
            ?: throw IOException("Gate: wire:initial-data not found")
        val csrfToken = livewireTokenRegex.find(html)?.groupValues?.get(1)
            ?: throw IOException("Gate: CSRF token not found")
        val password = preferences.getString("website_password", defaultPassword)!!
            .ifBlank { defaultPassword }

        val wireData = wireDataStr.parseAs<LivewireInitialData>()
        val livewireHeaders = Headers.Builder()
            .set("Content-Type", "application/json")
            .set("X-CSRF-TOKEN", csrfToken)
            .set("X-Livewire", "true")
            .set("Accept", "text/html, application/xhtml+xml")
            .build()

        val submitPayload = LivewireRequest(
            fingerprint = wireData.fingerprint,
            serverMemo = wireData.serverMemo,
            updates = listOf(
                LivewireUpdate(
                    type = "syncInput",
                    payload = SyncInputPayload("s1", "password", password),
                ).toJsonElement(),
                LivewireUpdate(
                    type = "callMethod",
                    payload = CallMethodPayload("c1", "submit", emptyList()),
                ).toJsonElement(),
            ),
        )

        val submitRequest = Request.Builder()
            .url("$baseUrl/livewire/message/enter-secret")
            .headers(livewireHeaders)
            .fetch(Fetch.XHR.from(pageRequest.url))
            .post(submitPayload.toJsonRequestBody())
            .build()
        chain.proceed(submitRequest).close()
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        EditTextPreference(screen.context).apply {
            key = "website_password"
            title = "Mật khẩu truy cập website"
            summary = "Mặc định: $defaultPassword"
            setDefaultValue(defaultPassword)
        }.also(screen::addPreference)
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = parseMangaPage(client.get("$baseUrl/tim-kiem?sort=-views&filter[status]=2,1&page=$page", Fetch.DOCUMENT))

    private fun parseMangaPage(response: Response): MangasPage {
        val document = response.asJsoup()
        val mangaList = document.select("div.manga-vertical").map { element ->
            val linkElement = element.selectFirst("div.p-2 a")!!
            SManga(
                url = linkElement.absUrl("href").toStoredPath(),
                title = linkElement.text(),
                thumbnailUrl = element.selectFirst("div.cover")?.extractBackgroundImage(),
            )
        }

        val currentPage = response.request.url.queryParameter("page")?.toIntOrNull() ?: 1
        val hasNextPage = document.selectFirst("a[href*='page=${currentPage + 1}']") != null
        return MangasPage(mangaList, hasNextPage)
    }

    private fun String.toStoredPath(): String = toHttpUrlOrNull()?.let { it.pathSegments.joinToString("/", prefix = "/") } ?: this

    override suspend fun getLatestMangaList(page: Int): MangasPage = parseMangaPage(client.get("$baseUrl/tim-kiem?sort=-updated_at&filter[status]=2,1&page=$page", Fetch.DOCUMENT))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/tim-kiem".toHttpUrl().newBuilder().apply {
            filters.forEach { filter ->
                when (filter) {
                    is SortFilter -> addQueryParameter("sort", filter.toUriPart())
                    is StatusFilter -> addQueryParameter("filter[status]", filter.toUriPart())
                    is GenreFilter -> {
                        val genres = filter.state.filter { it.state }.joinToString(",") { it.id }
                        if (genres.isNotEmpty()) addQueryParameter("filter[accept_genres]", genres)
                    }
                    else -> {}
                }
            }

            if (query.isNotBlank()) addQueryParameter("keyword", query)
            addQueryParameter("page", page.toString())
        }.build()

        return parseMangaPage(client.get(url, Fetch.DOCUMENT))
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "truyen") return null

        val slug = url.pathSegments.getOrNull(1) ?: return null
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
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = parseMangaDetails(document, manga.url),
            chapters = parseChapterList(document),
        )
    }

    private fun parseMangaDetails(document: Document, mangaUrl: String): SManga {
        val title = document.selectFirst("div.flex.flex-row.line-clamp-1 span.grow.text-lg")?.text()
            ?: document.selectFirst("span.grow.text-lg")!!.text()
        val genres = document.infoRow("Thể loại:")
            ?.select("a[href^='/the-loai/']")
            ?.map { it.chipText() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

        return SManga(
            url = mangaUrl,
            title = title,
            altTitles = document.parseAltTitles().filter { it != title },
            thumbnailUrl = document.selectFirst("div.cover-frame")?.extractBackgroundImage(),
            author = document.infoRow("Tác giả:")
                ?.select("a[href^='/tac-gia/']")
                ?.map { it.chipText() }
                ?.filter { it.isNotEmpty() }
                ?.joinToString()
                ?.ifEmpty { null },
            status = parseStatus(document.infoRow("Tình trạng:")?.text()),
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = SManga.ContentRating.Adults,
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("div.mg-plot [x-ref=content]"))
                .build(),
            genres = genres,
            stats = SManga.Stats(
                views = document.parseStatValue("Lượt xem:"),
                followers = document.parseFollowers(),
            ),
            extraInfo = listOfNotNull(
                document.infoRow("Nhóm dịch:")
                    ?.select("a[href^='/nhom-dich/']")
                    ?.map { it.chipText() }
                    ?.filter { it.isNotEmpty() }
                    ?.joinToString()
                    ?.ifEmpty { null }
                    ?.let { SManga.ExtraInfo("Nhóm dịch", it) },
                document.infoRow("Code:")?.selectFirst("span.font-bold")?.text()?.takeIf { it.isNotEmpty() }
                    ?.let { SManga.ExtraInfo("Code", it) },
                document.infoRow("Lần cuối:")?.selectFirst("> span.timeago[datetime]")?.attr("datetime")
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { SManga.ExtraInfo("Lần cuối", it) },
            ),
        )
    }

    private fun Document.infoRow(label: String): Element? = select("div")
        .firstOrNull { row -> row.selectFirst("> span.font-semibold")?.text() == label }

    private fun Element.chipText(): String = clone()
        .also { it.select(".abbreviation-number").remove() }
        .text()

    private fun Document.parseAltTitles(): List<String> {
        val cell = infoRow("Tên khác:")?.selectFirst("> span:not(.font-semibold)") ?: return emptyList()
        return cell.text()
            .split('|')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    private fun Document.parseStatValue(label: String): Long? {
        val row = infoRow(label) ?: return null
        val number = row.selectFirst(".abbreviation-number")
        return number?.attr("abbreviation")?.toLongOrNull()
            ?: number?.text()?.parseCount()
            ?: row.selectFirst("> span:not(.font-semibold)")?.text()?.parseCount()
    }

    private fun Document.parseFollowers(): Long? = select("span")
        .firstOrNull { it.text().startsWith("Theo dõi (") }
        ?.text()
        ?.substringAfter('(')
        ?.substringBefore(')')
        ?.toLongOrNull()

    private fun parseStatus(status: String?): SManga.Status {
        val text = status?.lowercase().orEmpty()
        return when {
            "hoàn thành" in text -> SManga.Status.COMPLETED
            "tiến hành" in text -> SManga.Status.ONGOING
            "tạm ngưng" in text || "tạm dừng" in text -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
    }

    private fun parseChapterList(document: Document): List<SChapter> = document.select("ul.overflow-y-auto li").mapNotNull { chapterRow ->
        val chapterLink = chapterRow.selectFirst("a[href^='/truyen/']")
            ?.takeIf { it.attr("href").count { char -> char == '/' } > 2 }
            ?: return@mapNotNull null
        val chapterName = chapterRow.selectFirst("a span.truncate.text-ellipsis")?.text().orEmpty()
        if (chapterName.isEmpty()) return@mapNotNull null
        val dateElement = chapterRow.selectFirst("span.timeago[datetime]") ?: return@mapNotNull null

        SChapter(
            url = chapterLink.absUrl("href").toStoredPath(),
            name = chapterName,
            scanlators = chapterRow.select("a[href^='/thanh-vien/']")
                .map { it.text() }
                .filter { it.isNotEmpty() }
                .distinct(),
            dateUpload = dateFormat.tryParseDateTime(dateElement.attr("datetime"), dateZone),
            stats = SChapter.Stats(
                views = chapterRow.selectFirst("span.abbreviation-number")?.let { number ->
                    number.attr("abbreviation").toLongOrNull() ?: number.text().parseCount()
                },
            ),
        )
    }.distinctBy { it.url }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val packedScript = document.select("script").map { it.data() }
            .firstOrNull { it.contains("eval(function(h,u,n,t,e,r)") }
            ?: return emptyList()

        val imageUrls = try {
            ViHentaiPacker.extractImageUrls(packedScript)
        } catch (_: Exception) {
            emptyList()
        }
        return imageUrls.mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/tim-kiem", Fetch.DOCUMENT).asJsoup()
        .select("label")
        .mapNotNull { element ->
            val id = genreIdRegex.matchEntire(element.attr("@click"))
                ?.groupValues
                ?.get(1)
                ?: return@mapNotNull null
            val name = element.text().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            GenreOption(name, id)
        }
        .distinctBy { it.id }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<GenreOption>>())

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val relatedSectionTitles = listOf("Truyện cùng tác giả", "Có thể bạn thích")

        return relatedSectionTitles.flatMap { sectionTitle ->
            document.select("h5")
                .firstOrNull { it.text() == sectionTitle }
                ?.parent()
                ?.select("div.flex.gap-2.w-full")
                .orEmpty()
                .mapNotNull { card ->
                    val link = card.selectFirst("a[href*=/truyen/]") ?: return@mapNotNull null
                    SManga(
                        url = link.absUrl("href").toStoredPath(),
                        title = link.text(),
                        thumbnailUrl = card.selectFirst("div.cover-sm")?.extractBackgroundImage(),
                    )
                }
        }
            .filterNot { it.url == manga.url }
            .distinctBy { it.url }
    }

    private fun Element.extractBackgroundImage(): String? = backgroundImageRegex.find(attr("style"))?.groupValues?.get(1)

    private val backgroundImageRegex = Regex("""background-image:\s*url\(['"]?(.*?)['"]?\)""")
    private val genreIdRegex = Regex("""toggleGenre\('(\d+)'\)""")
    private val wireInitialDataRegex = Regex("""wire:initial-data="([^"]+)["]""")
    private val livewireTokenRegex = Regex("""livewire_token\s*=\s*'([^']+)'""")
    private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
    private val dateZone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val defaultPassword = "5"
}
