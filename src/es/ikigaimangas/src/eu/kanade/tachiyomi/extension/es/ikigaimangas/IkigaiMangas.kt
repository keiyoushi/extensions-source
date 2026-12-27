package eu.kanade.tachiyomi.extension.es.ikigaimangas

import android.webkit.WebResourceResponse
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.addCookie
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.TURNSTILE_AREA
import keiyoushi.utils.WebViewTimeoutException
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstance
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.runWebView
import keiyoushi.utils.tryParseZonedDateTime
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.text.Normalizer
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

@Source
abstract class IkigaiMangas : KeiSource() {
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addCookie("is-adult-enabled" to "true")
        .rateLimit(2) { it.host == baseUrl.toHttpUrl().host }

    private val dateFormat = DateTimeFormatter.ofPattern("EEE MMM dd yyyy HH:mm:ss 'GMT'Z", Locale.ENGLISH)

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = client.get("$baseUrl/clasificacion/", Fetch.DOCUMENT).asJsoup()

        val mangaList = document.select("main div.grid > div.card").map { element ->
            element.toSManga(link = element.selectFirst(".card-actions > a.btn[href]")!!)
        }
        return MangasPage(mangaList, false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val latestUrl = baseUrl.toHttpUrl().newBuilder()
            .addQueryParameter("pagina", page.toString())
            .build()
        val document = client.get(latestUrl, Fetch.DOCUMENT).asJsoup()

        // Every page repeats the pinned series
        val mangaList = document.select("section[aria-labelledby=new-chapters-heading] > ul > li > a:not(:has(.ph--push-pin-fill))").map { it.toSManga() }
        return MangasPage(mangaList, document.hasNextPage())
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotEmpty()) {
            return qwikDataParse(query, filters.firstInstance<ContentFilter>(), getQuerySeriesList(), page)
        }

        val searchUrl = "$baseUrl/series/".toHttpUrl().newBuilder()
            .addQueryParameter("tipos[]", "comic")

        filters.forEach { filter ->
            when (filter) {
                is GenreFilter -> {
                    filter.state.forEach { genre ->
                        if (genre.state) {
                            searchUrl.addQueryParameter("generos[]", genre.id.toString())
                        }
                    }
                }
                is StatusFilter -> {
                    filter.state.forEach { status ->
                        if (status.state) {
                            searchUrl.addQueryParameter("estados[]", status.id.toString())
                        }
                    }
                }
                is SortByFilter -> {
                    searchUrl.addQueryParameter("ordenar", filter.selected)
                    searchUrl.addQueryParameter("direccion", if (filter.state?.ascending == true) "asc" else "desc")
                }
                else -> {}
            }
        }

        searchUrl.addQueryParameter("pagina", page.toString())

        val document = client.get(searchUrl.build(), Fetch.DOCUMENT).asJsoup()

        val mangaList = document.select("section[aria-labelledby=archive-heading] > ul > li > a").map { it.toSManga() }
        return MangasPage(mangaList, document.hasNextPage())
    }

    private fun Document.hasNextPage() = selectFirst("nav[aria-label=Paginación] > a:last-child:not([class*=btn-disabled])") != null

    private fun Element.toSManga(link: Element = this) = SManga(
        url = link.absUrl("href").toHttpUrl().pathSegments[1],
        title = selectFirst("h2, h3")!!.text(),
        thumbnailUrl = selectFirst("img")?.absUrl("src"),
    )

    private val seriesMutex = Mutex()
    private var seriesCache: SeriesCatalogue? = null

    private suspend fun getQuerySeriesList(): SeriesCatalogue = seriesMutex.withLock {
        seriesCache ?: fetchQuerySeriesList().also { seriesCache = it }
    }

    private suspend fun fetchQuerySeriesList(): SeriesCatalogue {
        val home = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        val coverBaseUrl = home.selectFirst("a[href^=/series/] img")!!.absUrl("src").toHttpUrl()
        // The WebView skips the client's base url lookup
        val url = getQfuncUrlFromWebView(home.location())
        val qfunc = url.queryParameter("qfunc")!!
        val payload = """{"_entry":"1","_objs":["\u0002_#s_$qfunc",["0"]]}"""
        val body = payload.toRequestBody()
        val headers = headersBuilder()
            .set("X-QRL", qfunc)
            .set("Content-Type", "application/qwik-json")
            .build()
        val series = client.post(url, headers, Fetch.XHR, body).parseAs<QwikData>().parseAsList<QwikSeriesDto>()
        return SeriesCatalogue(series, coverBaseUrl)
    }

    private fun qwikDataParse(query: String, contentFilter: ContentFilter, catalogue: SeriesCatalogue, page: Int): MangasPage {
        val searchTerm = query.toSearchTerm()

        val filteredSeries = catalogue.series
            .filter { it.type == "comic" && contentFilter.matches(it.isMature) }
            .filter { series -> series.titles.any { it.toSearchTerm().contains(searchTerm) } }

        val pagedSeries = filteredSeries
            .drop((page - 1) * PAGE_SIZE)
            .take(PAGE_SIZE)
            .map { it.toSManga(catalogue.coverBaseUrl) }

        return MangasPage(pagedSeries, filteredSeries.size > page * PAGE_SIZE)
    }

    private fun String.toSearchTerm() = Normalizer.normalize(this, Normalizer.Form.NFD)
        .replace(DIACRITICS_REGEX, "")
        .lowercase()

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "series") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/series/${manga.url}/"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val mainContent = document.selectFirst("main")!!

        return SMangaUpdate(
            manga = SManga(
                url = manga.url,
                title = mainContent.selectFirst("article h1")!!.text(),
                thumbnailUrl = mainContent.selectFirst("article img[alt^=Portada]")?.absUrl("src"),
                description = MarkdownDescription.Builder()
                    .description(mainContent.selectFirst("article h1 ~ p"))
                    .build(),
                status = parseStatus(mainContent.selectFirst("article a[href*=?estados]")?.text()),
                genres = mainContent.select("article a[href*=?generos]").map { it.text() },
                rating = parseRating(mainContent.selectFirst("button[aria-label=Calificar]")),
                stats = SManga.Stats(followers = mainContent.selectFirst("button[aria-pressed]:contains(Guardar) > span:last-child")?.text()?.parseSpanishCount()),
                extraInfo = listOf(
                    SManga.ExtraInfo("Traducciones por", mainContent.selectFirst("article a[href^=/grupos/] .truncate")?.text()),
                ),
            ),
            chapters = {
                if (!fetchChapters) {
                    chapters
                } else {
                    val firstPageChapters = document
                        .select("section > ul > li > a[href^=/capitulo/]")
                        .map(::chapterFromElement)

                    val lastPage = document.select("nav[aria-label=Paginación] > a[href*=pagina=]")
                        .maxOfOrNull { it.absUrl("href").toHttpUrl().queryParameter("pagina")!!.toInt() } ?: 1

                    val remainingChapters = coroutineScope {
                        (2..lastPage).map { page ->
                            async {
                                val url = getMangaUrl(manga)
                                    .toHttpUrl()
                                    .newBuilder()
                                    .addQueryParameter("pagina", page.toString())
                                    .build()

                                client.get(url, Fetch.DOCUMENT).asJsoup()
                                    .select("section > ul > li > a[href^=/capitulo/]")
                                    .map(::chapterFromElement)
                            }
                        }.awaitAll()
                    }.flatten()

                    firstPageChapters + remainingChapters
                }
            },
        )
    }

    private fun parseStatus(status: String?): SManga.Status = when (status?.lowercase()) {
        "abandonada" -> SManga.Status.DROPPED
        "cancelada" -> SManga.Status.CANCELLED
        "completa" -> SManga.Status.COMPLETED
        "en curso" -> SManga.Status.ONGOING
        "hiatus" -> SManga.Status.ON_HIATUS
        else -> SManga.Status.UNKNOWN
    }

    private fun parseRating(button: Element?): SManga.Rating? {
        // Reads "Calificar" on an unrated series
        val value = button?.firstElementChild()?.text()?.replace(',', '.')?.toDoubleOrNull() ?: return null
        return SManga.Rating.of(value, 5, button.lastElementChild()?.text()?.parseSpanishCount())
    }

    private fun String.parseSpanishCount() = replace(" mil", "K").parseCount()

    private fun chapterFromElement(element: Element) = SChapter(
        url = getUrlWithoutDomain(element.absUrl("href")),
        name = element.selectFirst("h3")!!.text(),
        dateUpload = dateFormat.tryParseZonedDateTime(element.selectFirst("time")?.attr("datetime")?.substringBefore(" (")),
        stats = SChapter.Stats(
            views = element.selectFirst("span:has(> .ph--eye-duotone)")?.text()?.parseSpanishCount(),
            likes = element.selectFirst("span:has(> .ph--heart-duotone)")?.text()?.parseSpanishCount(),
        ),
    )

    // Parallel chapter loads share one reader pass
    private val readerMutex = Mutex()

    override suspend fun getPageList(chapter: SChapter): List<Page> = readerMutex.withLock {
        val pages = fetchPageUrls(chapter) ?: run {
            requestReaderPass(getChapterUrl(chapter))
            checkNotNull(fetchPageUrls(chapter)) { LOCKED_PAGES_ERROR }
        }
        pages.mapIndexed { i, url -> Page(i, imageUrl = url) }
    }

    // Null without the site's 24 hour reader pass
    private suspend fun fetchPageUrls(chapter: SChapter): List<String>? {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        if (document.selectFirst(LOCKED_PAGES_AREA) != null) return null
        return document.select("main img[alt^=Página]").map { it.absUrl("src") }
    }

    private suspend fun requestReaderPass(url: String) {
        try {
            runWebView<Unit>(timeout = 60.seconds) {
                userAgent = headers["User-Agent"]!!

                // Its full-screen ad opens over the check
                interceptRequest { request ->
                    if (request.url.host == AD_HOST) WebResourceResponse(null, null, null) else null
                }

                // The pass usually comes by itself; otherwise Cloudflare or the site asks for a tap
                var shown = false
                var challengedSince: TimeMark? = null
                var challengeShown = false
                poll {
                    evaluateJs(
                        """
                            (() => {
                                if (document.readyState === "loading") return "loading";
                                if (!document.querySelector("main")) return window._cf_chl_opt ? "challenge" : "loading";
                                const rest = document.querySelector("$LOCKED_PAGES_AREA");
                                if (!rest) return "unlocked";
                                return rest.querySelector(".loading-spinner") ? "loading" : "check";
                            })()
                        """.trimIndent(),
                    ) { state ->
                        when (state.parseAs<String?>()) {
                            "unlocked" -> resolve(Unit)
                            "loading" -> {
                                challengedSince = null
                                challengeShown = false
                                hideFromUser()
                            }
                            // Shown once per challenge: the whole page would show once the ticked checkbox is gone
                            "challenge" -> if (!challengeShown) {
                                val since = challengedSince ?: TimeSource.Monotonic.markNow().also { challengedSince = it }
                                if (since.elapsedNow() >= CHALLENGE_GRACE) challengeShown = showToUser(TURNSTILE_AREA)
                            }
                            // Called again while shown, as a rotation hides it and the puzzle changes the area
                            "check" -> if (showToUser(CHECK_AREA)) {
                                shown = true
                            } else if (!shown) {
                                reject(Exception(LOCKED_PAGES_ERROR))
                            }
                        }
                    }
                }

                loadUrl(url)
            }
        } catch (e: WebViewTimeoutException) {
            throw Exception(LOCKED_PAGES_ERROR, e)
        }
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        ContentFilter(),
        Filter.Header("Nota: Al buscar por texto solo se aplica el filtro de contenido."),
        Filter.Separator(),
        SortByFilter("Ordenar por", getSortProperties()),
        StatusFilter("Estados", getStatusFilters()),
        GenreFilter("Géneros", getGenreFilters()),
    )

    private suspend fun getQfuncUrlFromWebView(url: String): HttpUrl = runWebView(timeout = 20.seconds) {
        val pool = ('a'..'z') + ('A'..'Z')
        val interfaceName = (1..(10..20).random())
            .map { pool.random() }
            .joinToString("")

        blockImages = true
        userAgent = headers["User-Agent"]!!

        webMessageBridge(interfaceName) { message, replyProxy ->
            val qfuncUrl = message.toHttpUrlOrNull() ?: return@webMessageBridge
            val originHost = replyProxy.sourceOrigin?.toHttpUrlOrNull()?.host
            if (replyProxy.isMainFrame != false && (originHost == null || originHost == qfuncUrl.host)) {
                resolve(qfuncUrl)
            }
        }

        injectAtDocumentStart(
            """
                (function () {
                    const originalFetch = window.fetch;
                    window.fetch = function (resource) {
                        const url = typeof resource === "string" ? resource : resource?.url ?? "";
                        if (/[?&]qfunc=/.test(url)) {
                            window.$interfaceName.postMessage(new URL(url, location.href).href);
                            return new Promise(() => {});
                        }
                        return originalFetch.apply(this, arguments);
                    };

                    const clickSearch = () => {
                        const interval = setInterval(() => {
                            const button = document.querySelector("button[aria-label=Buscar]");
                            if (button) {
                                clearInterval(interval);
                                button.click();
                            }
                        }, 500);
                    };
                    if (document.readyState === "loading") {
                        document.addEventListener("DOMContentLoaded", clickSearch);
                    } else {
                        clickSearch();
                    }
                })();
            """.trimIndent(),
        )

        loadUrl(url)
    }

    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> {
        val document = client.get(DOMAIN_URL, Fetch.DOCUMENT).asJsoup()
        val scriptUrl = document.selectFirst("button[on:click]:containsOwn(Ir al sitio)")!!.attr("on:click")
        val script = client.get("$DOMAIN_URL/build/$scriptUrl", Fetch.SCRIPT).body.string()
        val domain = script.substringAfter("i(\"").substringBefore("\"")
        return listOf(client.get(domain, Fetch.DOCUMENT).use { it.request.url.toString() })
    }

    companion object {
        private const val DOMAIN_URL = "https://ikigaimangas.com"
        private const val PAGE_SIZE = 20
        private const val LOCKED_PAGES_AREA = "section[aria-label='Resto del capítulo']"

        // Not the whole section: it fills the screen, and showToUser fails on the -0 its top edge measures as
        private const val CHECK_AREA = "$LOCKED_PAGES_AREA > div:last-child"
        private val CHALLENGE_GRACE = 5.seconds
        private const val AD_HOST = "securepubads.g.doubleclick.net"
        private const val LOCKED_PAGES_ERROR = "Abre la serie en WebView, entra al capítulo y pulsa Continuar"
        private val DIACRITICS_REGEX = Regex("""\p{Mn}+""")
    }
}
