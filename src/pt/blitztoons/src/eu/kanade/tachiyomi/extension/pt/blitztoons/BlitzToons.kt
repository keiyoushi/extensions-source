package eu.kanade.tachiyomi.extension.pt.blitztoons

import android.webkit.WebResourceResponse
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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.WebViewTimeoutException
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.runWebView
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParse
import keiyoushi.utils.tryParseZonedDateTime
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

@Source
abstract class BlitzToons : KeiSource() {

    override val supportsFilterFetching = true

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(catalogUrl("populares", page))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(catalogUrl("recentes", page))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/obras".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) addQueryParameter("q", query.trim())
            filters.filterIsInstance<QueryFilter>().forEach { filter ->
                filter.value?.let { addQueryParameter(filter.param, it) }
            }
            addQueryParameter("p", page.toString())
        }.build()
        return getMangaList(url)
    }

    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        if (!url.isSiteUrl() || url.pathSegments != listOf("obras")) return super.getMangasByUrl(url, page)
        val listUrl = "$baseUrl/obras".toHttpUrl().newBuilder()
            .encodedQuery(url.encodedQuery)
            .setQueryParameter("p", page.toString())
            .build()
        return getMangaList(listUrl)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val segments = url.pathSegments
        if (!url.isSiteUrl() || segments.size < 2 || segments[0] !in setOf("obra", "ler") || segments[1].isEmpty()) return null
        val mangaUrl = "/obra/${segments[1]}"
        return client.get("$baseUrl$mangaUrl", Fetch.DOCUMENT).asJsoup().toSManga(mangaUrl).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(document.toSManga(manga.url), document.toSChapters())
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val document = client.get(chapterUrl, Fetch.DOCUMENT).let { response ->
            if (response.header("x-cache-status") !in STALE_CACHE_STATUSES) return@let response
            response.close()
            client.get(chapterUrl, Fetch.DOCUMENT, CacheControl.FORCE_NETWORK)
        }.asJsoup()
        // Novel chapters are text
        if (document.selectFirst("img.page") == null) return emptyList()
        return readerImages(document).mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl) }
    }

    private suspend fun readerImages(document: Document): List<String> {
        val placeholders = document.select("img.page").map { it.absUrl("src") }
        val siteHost = baseUrl.toHttpUrl().host
        return try {
            runWebView {
                userAgent = headers["User-Agent"]!!
                interceptRequest { request ->
                    when {
                        request.requestHeaders["Accept"].orEmpty().startsWith("image/") -> webResponse("image/svg+xml", EMPTY_SVG)
                        request.url.host == siteHost -> proxyRequest(request, client) ?: webResponse("text/plain", "")
                        else -> webResponse("text/plain", "")
                    }
                }
                poll(POLL_INTERVAL) {
                    evaluateJs(PAGE_IMAGES_SCRIPT) { result ->
                        if (result == "\"error\"") return@evaluateJs reject(IOException(READER_FAILED))
                        val images = result.parseAs<List<String>?>().orEmpty()
                        if (images.size == placeholders.size && images.none(placeholders::contains)) resolve(images)
                    }
                }
                loadData(document.location(), document.outerHtml())
            }
        } catch (e: WebViewTimeoutException) {
            throw IOException(READER_FAILED, e)
        }
    }

    private fun webResponse(mimeType: String, body: String) = WebResourceResponse(mimeType, "utf-8", body.byteInputStream())

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/obras", Fetch.DOCUMENT).asJsoup()
        .select(".filter-gen a.chip[href*=genero=]")
        .map { it.text() to it.absUrl("href").toHttpUrl().queryParameter("genero")!! }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<Pair<String, String>>>())

    private fun catalogUrl(order: String, page: Int) = "$baseUrl/obras".toHttpUrl().newBuilder()
        .addQueryParameter("ordem", order)
        .addQueryParameter("p", page.toString())
        .build()

    private suspend fun getMangaList(url: HttpUrl): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("article.card").map { it.toSManga() }
        return MangasPage(mangas, document.selectFirst("nav.pager a:containsOwn(Próxima)") != null)
    }

    private fun Element.toSManga(): SManga {
        val link = selectFirst(".card-title a")!!
        return SManga(
            url = link.absUrl("href").toHttpUrl().encodedPath,
            title = link.text(),
            thumbnailUrl = selectFirst(".card-cover img")?.absUrl("src"),
        )
    }

    private fun Document.toSManga(mangaUrl: String): SManga {
        val rating = siteStat("notas")
        return SManga(
            url = mangaUrl,
            title = selectFirst(".sbanner-txt h1")!!.text(),
            altTitles = selectFirst(".sbanner-txt .salt")?.text()?.split(", ").orEmpty(),
            thumbnailUrl = selectFirst("img.sbanner-cover")?.absUrl("src"),
            genres = select(".sgenres span").mapNotNull { it.textOrNull() }.distinct(),
            status = when (selectFirst(".smeta div:has(dt:containsOwn(Status)) dd")?.text()?.lowercase()) {
                "em lançamento" -> SManga.Status.ONGOING
                "completo" -> SManga.Status.COMPLETED
                "hiato" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
            rating = SManga.Rating.of(
                rating?.selectFirst("strong")?.text()?.removePrefix("★ ")?.toDoubleOrNull(),
                max = 10,
                votes = rating?.selectFirst("span")?.text()?.parseCount(),
            ),
            stats = SManga.Stats(
                views = statCount("leituras"),
                followers = statCount("favoritos"),
            ),
            description = MarkdownDescription.Builder()
                .info(selectFirst(".sbanner-txt .pill")?.text())
                .description(selectFirst(".syn"), keepNewlines = true)
                .build(),
        )
    }

    private fun Document.siteStat(label: String) = selectFirst(".sstat:has(span:containsOwn($label))")

    // parseCount doesn't know "5.2 mil" and "1.2 mi"
    private fun Document.statCount(label: String) = siteStat(label)?.selectFirst("strong")?.text()
        ?.replace(" mil", "K")?.replace(" mi", "M")?.parseCount()

    private fun Document.toSChapters(): List<SChapter> = select("ul.chaplist li.chap").map { item ->
        val link = item.selectFirst("a.chap-alvo")!!
        SChapter(
            url = link.absUrl("href").toHttpUrl().encodedPath,
            name = link.selectFirst(".chap-nome")!!.text(),
            number = item.attr("data-num").toDoubleOrNull(),
            dateUpload = parseDate(item.selectFirst("time[datetime]")?.attr("datetime")),
        )
    }

    // Some renders of a page have the dates as "Tue Dec 22 2026 04:26:16 GMT+0100 (Central European Standard Time)"
    private fun parseDate(date: String?): Long = if (date != null && "GMT" in date) {
        JS_DATE_FORMAT.tryParseZonedDateTime(date.substringBefore(" ("))
    } else {
        Instant.tryParse(date)
    }

    private fun HttpUrl.isSiteUrl() = host.removePrefix("www.") == baseUrl.toHttpUrl().host

    companion object {
        private val STALE_CACHE_STATUSES = setOf("STALE", "UPDATING")
        private val JS_DATE_FORMAT = DateTimeFormatter.ofPattern("EEE MMM dd yyyy HH:mm:ss 'GMT'Z", Locale.ENGLISH)

        private val POLL_INTERVAL = 100.milliseconds
        private const val EMPTY_SVG = "<svg xmlns='http://www.w3.org/2000/svg'/>"
        private const val PAGE_IMAGES_SCRIPT = "document.querySelector('.pg-aviso') ? 'error' : Array.from(document.querySelectorAll('img.page'), (img) => img.src)"
        private const val READER_FAILED = "O leitor do site não carregou as páginas, tente novamente"
    }
}
