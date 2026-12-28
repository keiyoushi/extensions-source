package eu.kanade.tachiyomi.extension.es.kumanga

import android.webkit.WebResourceResponse
import eu.kanade.tachiyomi.network.HttpException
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
import keiyoushi.utils.WebViewTimeoutException
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.decodeHex
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.runWebView
import keiyoushi.utils.textOrNull
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.nodes.Document
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

@Source
abstract class Kumanga : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(2) {
        it.host == baseUrl.toHttpUrl().host && !it.encodedPath.startsWith("/assets/")
    }

    private val siteDomain get() = baseUrl.toHttpUrl().topPrivateDomain()!!

    private val redirectClient by lazy { client.newBuilder().followRedirects(false).build() }

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val document = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        val elements = document.select(".update_item h4 a").ifEmpty { document.select("h4 a[href*=/manga/]") }
        val mangas = elements.map { element ->
            val url = element.absUrl("href").toHttpUrl().encodedPath
            SManga(url = url, title = element.text(), thumbnailUrl = coverUrl(url.toMangaId()))
        }.distinctBy { it.url }
        return MangasPage(mangas, false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("mangalist")
            filters.filterIsInstance<CheckBoxGroup>().forEach { group ->
                val values = group.state.filter { it.state }.joinToString("-") { it.value }
                if (values.isNotEmpty()) addQueryParameter(group.param, values)
            }
            if (query.isNotBlank()) addQueryParameter("keywords", query.trim())
            addQueryParameter("page", page.toString())
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("a[href*=/manga/]:has(h3)").map { element ->
            SManga(
                url = element.absUrl("href").toHttpUrl().encodedPath,
                title = element.selectFirst("h3")!!.text(),
                thumbnailUrl = element.selectFirst("img")?.absUrl("src"),
            )
        }
        val hasNextPage = document.selectFirst(".section-nav-pagination a[href]:has(.fa-chevron-right)") != null
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.topPrivateDomain() != siteDomain) return null
        if (url.pathSegments.firstOrNull() != "manga") return null
        val segment = url.pathSegments.getOrNull(1) ?: return null
        val mangaUrl = when {
            segment == "c" || segment == "leer" ->
                client.get(url, Fetch.DOCUMENT).asJsoup().selectFirst("a[href~=manga/\\d+/]")?.absUrl("href")?.toHttpUrl()
                    ?: return null
            segment.toIntOrNull() != null ->
                baseUrl.toHttpUrl().newBuilder().addPathSegment("manga").addPathSegment(segment).build()
            else -> return null
        }
        val document = client.get(mangaUrl, Fetch.DOCUMENT).asJsoup()
        val storedUrl = document.selectFirst("meta[property=og:url]")!!.absUrl("content").toHttpUrl().encodedPath
        return parseDetails(document, storedUrl).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val mangaUrl = getMangaUrl(manga)
        val document = client.get(mangaUrl, Fetch.DOCUMENT).asJsoup()
        val details = parseDetails(document, manga.url)
        val mangaId = manga.url.toMangaId()
        val total = document.infoValue("Capítulos disponibles")?.parseCount()?.toInt()
        val staticChapters = ChapterParser.parseChapters(document, mangaId, total)
        if (!fetchChapters || total == null || staticChapters.size >= total) {
            return SMangaUpdate(details, staticChapters)
        }
        val rendered = readChaptersFromWebView(mangaUrl, document.outerHtml(), mangaId, total)
        if (rendered.size < total) throw IOException("La lista de capítulos está incompleta")
        return SMangaUpdate(details, rendered)
    }

    private fun parseDetails(document: Document, url: String) = SManga(
        url = url,
        title = document.selectFirst("h1.media-name__main, h1")?.ownText()?.takeIf(String::isNotBlank)
            ?: document.selectFirst("meta[property=og:image:alt]")?.attr("content")?.takeIf(String::isNotBlank)
            ?: document.title(),
        thumbnailUrl = document.selectFirst("img.lazy-loaded")?.absUrl("data-src")?.takeIf(String::isNotBlank)
            ?: document.selectFirst("meta[property=og:image]")?.absUrl("content")?.takeIf(String::isNotBlank)
            ?: coverUrl(url.toMangaId()),
        altTitles = document.selectFirst(".media-name__alt")?.text()?.split(", ").orEmpty(),
        rating = SManga.Rating.of(
            document.selectFirst("meta[itemprop=ratingValue]")?.attr("content")?.toDoubleOrNull()?.takeIf { it > 0 },
            max = 10,
            votes = document.selectFirst("meta[itemprop=ratingCount]")?.attr("content")?.toIntOrNull(),
        ),
        description = MarkdownDescription.Builder()
            .description(document.selectFirst("#idesc")?.textOrNull()?.takeIf { it != "Sin descripción." })
            .build(),
        extraInfo = listOf(SManga.ExtraInfo("Año de lanzamiento", document.infoValue("Año de lanzamiento"))),
        genres = listOfNotNull(document.infoValue("Tipo")) +
            document.select(".media-cats a")
                .ifEmpty { document.select("a[href*=/mangalist][href*=categories=]") }
                .map { it.text() },
        originalLanguage = comicTypeLanguage(document.infoValue("Tipo")),
        status = when (document.infoValue("Estado")?.lowercase()) {
            "en emisión" -> SManga.Status.ONGOING
            "finalizado" -> SManga.Status.COMPLETED
            "abandonado" -> SManga.Status.DROPPED
            else -> SManga.Status.UNKNOWN
        },
    )

    private fun Document.infoValue(title: String): String? = selectFirst(".media-info-list__item:has(.media-info-list__title:contains($title)) .media-info-list__value")?.textOrNull()
        ?: selectFirst("div:matchesOwn(^\\s*${Regex.escape(title)}) + div")?.textOrNull()

    private suspend fun readChaptersFromWebView(
        mangaUrl: String,
        html: String,
        mangaId: Int,
        expectedTotal: Int,
    ): List<SChapter> {
        val script = javaClass.getResource("/assets/chapters.js")!!.readText()
            .replace("__MANGA_ID__", mangaId.toString())
            .replace("__EXPECTED_TOTAL__", expectedTotal.toString())
        return try {
            runWebView<List<RenderedChapterDto>> {
                interceptRequest { request ->
                    val path = request.url.path.orEmpty().lowercase()
                    val host = request.url.host.orEmpty()
                    val isSameSite = host == siteDomain || host.endsWith(".$siteDomain")
                    val isBlockedAsset = BLOCKED_ASSET_EXTENSIONS.any(path::endsWith)
                    when {
                        !isSameSite || isBlockedAsset -> WebResourceResponse("text/plain", "utf-8", ByteArray(0).inputStream())
                        request.method.equals("GET", ignoreCase = true) -> proxyRequest(request, client)
                        else -> null
                    }
                }
                poll {
                    evaluateJs(script) { result ->
                        result.parseAs<List<RenderedChapterDto>?>()?.takeIf { it.isNotEmpty() }?.let(::resolve)
                    }
                }
                loadData(mangaUrl, html)
            }.map { it.toSChapter() }
        } catch (_: WebViewTimeoutException) {
            throw IOException("La lista de capítulos está incompleta")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw IOException(e.message, e)
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val readerUrl = if (chapter.url.startsWith("/manga/leer/")) {
            getChapterUrl(chapter)
        } else {
            val upload = redirectClient.get(getChapterUrl(chapter), Fetch.DOCUMENT, ensureSuccess = false).use { response ->
                response.header("Location") ?: run {
                    if (!response.isSuccessful) throw HttpException(response.code)
                    response.asJsoup()
                        .selectFirst("a.readButton, a[href*=/manga/leer/], a[href*=/manga/c/]")
                        ?.absUrl("href")
                        ?: return emptyList()
                }
            }
            baseUrl.toHttpUrl().newBuilder()
                .addPathSegments("manga/leer")
                .addPathSegment(baseUrl.toHttpUrl().resolve(upload)!!.pathSegments.last())
                .build()
                .toString()
        }
        val html = client.get(readerUrl, Fetch.DOCUMENT).body.string()
        val base = readerUrl.toHttpUrl()
        return readPaths(readerUrl, html).mapIndexed { index, path ->
            val url = base.resolve(path)!!
            val image = url.queryParameter("src")?.takeIf(HEX_REGEX::matches)?.decodeHex()?.decodeToString()?.toHttpUrlOrNull() ?: url
            Page(index, imageUrl = image.toString())
        }
    }

    private suspend fun readPaths(readerUrl: String, html: String): List<String> {
        val script = javaClass.getResource("/assets/pages.js")!!.readText()
        return try {
            runWebView<List<String>> {
                interceptRequest { request ->
                    val path = request.url.path.orEmpty()
                    val host = request.url.host.orEmpty()
                    if (path.endsWith(".js") && (host == siteDomain || host.endsWith(".$siteDomain") || "alpinejs" in path)) {
                        proxyRequest(request, client)
                    } else {
                        WebResourceResponse("text/plain", "utf-8", ByteArray(0).inputStream())
                    }
                }
                poll {
                    evaluateJs(script) { result ->
                        result.parseAs<List<String>?>()?.takeIf { it.isNotEmpty() }?.let(::resolve)
                    }
                }
                loadData(readerUrl, html)
            }
        } catch (_: WebViewTimeoutException) {
            throw IOException("No se encontró la lista de páginas")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw IOException(e.message, e)
        }
    }

    override fun getImageRequest(page: Page): Request {
        val url = page.imageUrl!!.toHttpUrl()
        if (!url.host.endsWith(".googleusercontent.com")) return super.getImageRequest(page)
        return Request.Builder().url(url).headers(headersBuilder().removeAll("Referer").build()).build()
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        TypeFilter(),
        StatusFilter(),
        GenreFilter(),
    )

    private fun coverUrl(id: Int) = "https://static.$siteDomain/manga/${(id + 2499) / 2500}/$id.jpg"

    private fun String.toMangaId() = baseUrl.toHttpUrl().resolve(this)!!.pathSegments[1].toInt()

    companion object {
        private val HEX_REGEX = Regex("(?:[0-9A-Fa-f]{2})+")
        private val BLOCKED_ASSET_EXTENSIONS = listOf(
            ".css",
            ".png",
            ".jpg",
            ".jpeg",
            ".gif",
            ".webp",
            ".svg",
            ".ico",
            ".woff",
            ".woff2",
            ".ttf",
            ".eot",
        )
    }
}
