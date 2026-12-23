package eu.kanade.tachiyomi.extension.pt.xxxyaoi

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.toJsonString
import keiyoushi.utils.tryParseDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Source
abstract class XXXYaoi : KeiSource() {

    override val supportsFilterFetching = true

    override val supportsRelatedMangas = true

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(::imageInterceptor)
        rateLimit(3, 1.seconds)
    }

    override fun getHomeUrl() = "$baseUrl/biblioteca/"

    override suspend fun getPopularMangaList(page: Int) = libraryPage(page)

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            if (page > 1) addPathSegment("page").addPathSegment(page.toString()).addPathSegment("")
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select(".page-item-detail").mapNotNull { card ->
            val link = card.selectFirst("h3 a[href]") ?: return@mapNotNull null
            SManga(
                url = link.seriesPath() ?: return@mapNotNull null,
                title = link.textOrNull() ?: return@mapNotNull null,
                thumbnailUrl = card.selectFirst("img")?.cover(),
            )
        }
        return MangasPage(mangas, document.selectFirst("a[rel=next]") != null)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = libraryPage(
        page = page,
        orderby = filters.firstInstance<SortFilter>().value,
        search = query.trim(),
        status = filters.firstInstance<StatusFilter>().value,
        genre = filters.firstInstanceOrNull<GenreFilter>()?.value,
    )

    private suspend fun libraryPage(page: Int, orderby: String? = null, search: String = "", status: String? = null, genre: String? = null): MangasPage {
        val libraryUrl = getHomeUrl().toHttpUrl().newBuilder().apply {
            if (search.isNotEmpty()) addQueryParameter("search", search)
            if (genre != null) addQueryParameter("genre", genre)
        }.build()
        if (page == 1 && orderby == null && status == null) {
            val document = client.get(libraryUrl, Fetch.DOCUMENT).asJsoup()
            libraryScript = document.libraryScript()
            val totalPages = document.selectFirst("[data-total-pages]")?.attrOrNull("data-total-pages")?.toIntOrNull() ?: 1
            return MangasPage(parseCards(document), totalPages > 1)
        }

        val query = mapOf(
            "pg" to page.toString(),
            "orderby" to (orderby ?: "latest"),
            "search" to search,
            "status" to status.orEmpty(),
            "genre" to genre.orEmpty(),
        )
        val result = libraryScript?.let { cached ->
            try {
                libraryPost(cached, libraryUrl, query)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                null
            }
        } ?: try {
            val script = client.get(libraryUrl, Fetch.DOCUMENT).asJsoup().libraryScript().also { libraryScript = it }
            libraryPost(script ?: throw IOException(LIBRARY_CHANGED), libraryUrl, query)
        } catch (e: Exception) {
            libraryScript = null
            throw e
        }
        return MangasPage(parseCards(result.html.asJsoup(libraryUrl.toString())), result.currentPage < result.totalPages)
    }

    private fun Document.libraryScript() = PageScript.reading(this, "#xyaoi-cards-container")

    private suspend fun libraryPost(script: PageScript, libraryUrl: HttpUrl, query: Map<String, String>): LibraryResult {
        val result = script.run(query)
        val request = result.requests.find { it.fields.isNotEmpty() } ?: throw IOException(LIBRARY_CHANGED)
        val ajaxUrl = request.url.toHttpUrl()
        client.cookieJar.saveFromResponse(ajaxUrl, result.cookies.mapNotNull { Cookie.parse(ajaxUrl, it) })
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .apply { request.fields.forEach { (name, value) -> addFormDataPart(name, value) } }
            .build()
        val response = try {
            client.post(ajaxUrl, Fetch.XHR.from(libraryUrl), body).parseAs<LibraryResponse>()
        } catch (e: HttpException) {
            throw IOException(LIBRARY_REFUSED, e)
        }
        return response.data?.takeIf { response.success } ?: throw IOException(LIBRARY_REFUSED)
    }

    @Volatile
    private var libraryScript: PageScript? = null

    private fun parseCards(document: Document) = document.select(".xyaoi-card-details").mapNotNull { details ->
        val link = details.selectFirst("a[href]") ?: return@mapNotNull null
        val card = details.parent()!!
        SManga(
            url = link.seriesPath() ?: return@mapNotNull null,
            title = link.textOrNull() ?: return@mapNotNull null,
            thumbnailUrl = card.selectFirst("img")?.cover(),
            status = card.selectFirst("[class*=status]")?.text().toStatus(),
        )
    }.distinctBy { it.url }

    override suspend fun getMangaUpdate(manga: SManga, chapters: List<SChapter>, fetchDetails: Boolean, fetchChapters: Boolean): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseDetails(document).apply { url = manga.url }, parseChapters(document))
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "bl" || url.pathSegments.size < 2) return null
        val seriesUrl = url.newBuilder().encodedPath("/").addPathSegment("bl").addPathSegment(url.pathSegments[1]).addPathSegment("").query(null).build()
        return parseDetails(client.get(seriesUrl, Fetch.DOCUMENT).asJsoup()).apply { initialized = true }
    }

    private fun parseDetails(document: Document): SManga {
        val type = document.property("TIPO")
        val rating = document.property("CLASSIFICAÇÃO")
        return SManga(
            url = document.location().toHttpUrl().encodedPath,
            title = document.selectFirst("h1")!!.textOrNull()!!,
            altTitles = document.selectFirst("#xyaoi-alt-content")?.text()?.split(ALT_TITLE_SEPARATOR)?.map(String::trim)?.filter(String::isNotEmpty).orEmpty(),
            thumbnailUrl = document.selectFirst(".xyaoi-cover-img")?.cover(),
            author = document.select("a[href*=/author/]").eachText().joinToString().ifEmpty { null },
            artist = document.select("a[href*=/artist/]").eachText().joinToString().ifEmpty { null },
            status = document.property("STATUS").toStatus(),
            originalLanguage = when (type?.substringBefore(' ')?.lowercase()) {
                "manga", "mangá" -> "ja"
                "manhwa" -> "ko"
                "manhua" -> "zh"
                else -> null
            },
            contentRating = when {
                rating == null -> null
                "🔞" in rating -> SManga.ContentRating.Adults
                "Livre" in rating -> SManga.ContentRating.Everyone
                else -> null
            },
            description = MarkdownDescription.Builder()
                .description(document.selectFirst(".xyaoi-synopsis-text"))
                .build(),
            genres = buildList {
                type?.let(::add)
                addAll(document.select(".xyaoi-genres-pills-list a").eachText())
            }.distinct(),
            extraInfo = listOf(
                SManga.ExtraInfo("Lançamento", document.property("LANÇAMENTO")),
                SManga.ExtraInfo("Info", document.property("INFO")),
                SManga.ExtraInfo("Classificação", rating),
            ),
        )
    }

    private fun parseChapters(document: Document): List<SChapter> {
        val mangaUrl = document.location().toHttpUrl()
        val mangaPath = mangaUrl.encodedPath
        val scan = document.property("SCAN")
        val rows = document.select("a.xyaoi-chapter-row")
        val hrefs = PageScript.reading(document, "a.xyaoi-chapter-row")?.run()?.hrefs.orEmpty()
        val chapters = rows.zip(hrefs).mapNotNull { (row, href) ->
            val chapterUrl = href?.toHttpUrlOrNull()?.takeIf { it.host == mangaUrl.host } ?: return@mapNotNull null
            SChapter(
                url = chapterUrl.encodedPath.removePrefix(mangaPath).trimEnd('/'),
                name = row.select("header > span")
                    .filterNot { span -> span.classNames().any { it.startsWith("xyaoi-chap-") } || span.text() == "NOVO" }
                    .joinToString(" ") { it.text() }
                    .ifEmpty { return@mapNotNull null },
                dateUpload = parseDate(row.selectFirst("time")?.text()),
                scanlators = listOfNotNull(scan),
                thumbnail = row.selectFirst(".xyaoi-chapter-thumb-wrapper:not(.has-fallback) img")?.attrOrNull("abs:src")?.let { SChapter.Thumbnail(it) },
                memo = buildJsonObject { put("mangaPath", mangaPath) },
            )
        }
        if (rows.isNotEmpty() && chapters.isEmpty()) throw IOException("Não foi possível ler a lista de capítulos, atualize a extensão")
        return chapters
    }

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val sameCreators = document.select(".related-manga .related-reading-wrap").mapNotNull { item ->
            val link = item.selectFirst(".widget-title a") ?: return@mapNotNull null
            SManga(
                url = link.seriesPath() ?: return@mapNotNull null,
                title = link.textOrNull() ?: return@mapNotNull null,
                thumbnailUrl = item.selectFirst("img")?.cover(),
            )
        }
        val scanWorks = document.select("a.xyaoi-scan-work-item").mapNotNull { link ->
            SManga(
                url = link.seriesPath() ?: return@mapNotNull null,
                title = link.attrOrNull("title") ?: return@mapNotNull null,
                thumbnailUrl = link.selectFirst("img")?.cover(),
            )
        }
        return (sameCreators + scanWorks).distinctBy { it.url }
    }

    override fun getChapterUrl(chapter: SChapter): String = chapterUrl(chapter).toString()

    private fun chapterUrl(chapter: SChapter): HttpUrl = seriesUrl(chapter).newBuilder().addEncodedPathSegments(chapter.url).addPathSegment("").build()

    private fun seriesUrl(chapter: SChapter): HttpUrl {
        val mangaPath = chapter.memo.getStringOrNull("mangaPath") ?: throw IOException("Atualize a lista de capítulos")
        return baseUrl.toHttpUrl().newBuilder().encodedPath(mangaPath).build()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = chapterUrl(chapter)
        val document = client.get(chapterUrl, Fetch.DOCUMENT.from(seriesUrl(chapter))).asJsoup()
        val reader = PageScript.reading(document, ".reading-content [^data-]")?.run()
        val siteKey = reader?.siteKey
        val images = reader?.requests.orEmpty().filter { IMAGE_PATH in it.url }.distinctBy { it.url }
        if (siteKey == null || images.isEmpty()) {
            // Video chapters embed a player; chapters without pages are served the series page
            if (document.selectFirst("iframe[src*=player]") != null || document.selectFirst("#wp-manga-current-chap") == null) return emptyList()
            throw IOException("Não foi possível ler as páginas do capítulo, atualize a extensão")
        }
        val pageUrl = chapterUrl.newBuilder().fragment(ReaderImages(siteKey, images.first().headers).toJsonString()).build().toString()
        return images.mapIndexed { index, image -> Page(index, url = pageUrl, imageUrl = image.url) }
    }

    override fun getImageRequest(page: Page): Request {
        val pageUrl = page.url.toHttpUrl()
        val chapterUrl = pageUrl.newBuilder().fragment(null).build()
        val reader = pageUrl.fragment!!.parseAs<ReaderImages>()
        return super.getImageRequest(page).newBuilder()
            .apply { reader.headers.forEach { (name, value) -> header(name, value) } }
            .fetch(Fetch.XHR.from(chapterUrl))
            .tag(ReaderChapter::class.java, ReaderChapter(chapterUrl.toString(), reader.siteKey))
            .build()
    }

    private class ReaderChapter(val url: String, val siteKey: String)

    private class FailedSession(val at: Instant, val error: IOException)

    private val sessionLock = Any()

    private var failedSession: FailedSession? = null

    private fun imageInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val chapter = request.tag(ReaderChapter::class.java) ?: return chain.proceed(request)
        val sent = imageSession(chain, chapter, rejected = null)
        val response = chain.proceed(request)
        if (response.code !in SESSION_REFUSED || response.header("cf-mitigated") != null) return response
        response.close()
        imageSession(chain, chapter, rejected = sent)
        return chain.proceed(request)
    }

    // The reader's image cookies, reused until shortly before they expire; a failed solve replays for 10 s
    private fun imageSession(chain: Interceptor.Chain, chapter: ReaderChapter, rejected: Long?): Long = synchronized(sessionLock) {
        val now = Clock.System.now()
        sessionExpiry()?.takeIf { it != rejected && Instant.fromEpochSeconds(it) - now > SESSION_MARGIN }?.let { return it }
        failedSession?.takeIf { now - it.at < 10.seconds }?.let { throw it.error }

        try {
            val token = runBlocking { getTurnstileToken(chapter.url, chapter.siteKey) }
            val gateRequest = Request.Builder()
                .url(baseUrl.toHttpUrl().newBuilder().addPathSegment("xy-gate").build())
                .headers(headers)
                .post(GateRequest(token).toJsonRequestBody())
                .fetch(Fetch.XHR.from(chapter.url))
                .build()
            val gate = chain.proceed(gateRequest).use { response ->
                response.takeIf { it.isSuccessful }?.parseAs<GateResponse>()
            }
            if (gate?.ok != true) throw IOException(GATE_REFUSED)
            sessionExpiry() ?: throw IOException(GATE_REFUSED)
        } catch (e: Exception) {
            val error = e as? IOException ?: IOException(e.message, e)
            if (e !is CancellationException) failedSession = FailedSession(now, error)
            throw error
        }
    }

    private fun sessionExpiry(): Long? = client.cookieJar.loadForRequest(baseUrl.toHttpUrl())
        .firstOrNull { it.name == SESSION_COOKIE }?.value?.toLongOrNull()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<Genre>>().orEmpty()
        return FilterList(
            buildList {
                add(SortFilter())
                add(StatusFilter())
                if (genres.isNotEmpty()) add(GenreFilter(genres))
            },
        )
    }

    override suspend fun fetchFilterData(): JsonElement = client.get(getHomeUrl(), Fetch.DOCUMENT).asJsoup()
        .select("[data-genre]")
        .mapNotNull { element ->
            val slug = element.attrOrNull("data-genre") ?: return@mapNotNull null
            Genre(element.selectFirst("> span")!!.text(), slug)
        }
        .distinctBy { it.slug }
        .toJsonElement()

    private fun Document.property(label: String) = selectFirst(":matchesOwn(^$label$) + *:not(:containsOwn(Não informado))")?.textOrNull()

    private fun Element.seriesPath() = attrOrNull("abs:href")?.toHttpUrlOrNull()?.encodedPath?.takeIf(SERIES_PATH::matches)

    private fun Element.cover() = attrOrNull("abs:src")?.replace(RESIZED_REGEX, "")

    private fun String?.toStatus(): SManga.Status {
        val status = this?.lowercase() ?: return SManga.Status.UNKNOWN
        return when {
            "andamento" in status -> SManga.Status.ONGOING
            "conclu" in status -> SManga.Status.COMPLETED
            "hiatus" in status -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
    }

    private fun parseDate(date: String?): Long {
        val value = date?.lowercase() ?: return 0
        val amount = AGO_REGEX.find(value)?.groupValues?.get(1)?.toLongOrNull() ?: return DATE_FORMAT.tryParseDate(value)
        val ago = when {
            "minuto" in value -> amount.minutes
            "hora" in value -> amount.hours
            "dia" in value -> amount.days
            else -> return 0
        }
        return (Clock.System.now() - ago).toEpochMilliseconds()
    }

    companion object {
        private const val SESSION_COOKIE = "xy_sl_exp"
        private const val IMAGE_PATH = "/WP-manga/data/"
        private const val LIBRARY_CHANGED = "Não foi possível ler a biblioteca do site, atualize a extensão"
        private const val LIBRARY_REFUSED = "A biblioteca do site recusou o pedido, tente novamente"
        private const val GATE_REFUSED = "O site não liberou as imagens do capítulo, tente novamente"
        private val SESSION_MARGIN = 2.minutes
        private val SESSION_REFUSED = setOf(403, 410)
        private val SERIES_PATH = Regex("""^/bl/[^/]+/$""")
        private val RESIZED_REGEX = Regex("""-\d+x\d+(?=\.\w+$)""")
        private val ALT_TITLE_SEPARATOR = Regex("[,;]")
        private val AGO_REGEX = Regex("""^(\d+) .+ atrás$""")
        private val SITE_ZONE = ZoneId.of("America/Sao_Paulo")
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT).withZone(SITE_ZONE)
    }
}
