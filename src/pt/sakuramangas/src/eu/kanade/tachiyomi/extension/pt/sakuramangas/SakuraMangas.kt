package eu.kanade.tachiyomi.extension.pt.sakuramangas

import android.util.LruCache
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.webviewpatch.webViewPatches
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.applicationContext
import keiyoushi.utils.asJsoup
import keiyoushi.utils.escapeMarkdown
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

@Source
abstract class SakuraMangas : KeiSource() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val webViewPatches = webViewPatches(applicationContext) { stripRequestedWith() }

    private val pages by lazy { SitePages(baseUrl, webViewPatches) { headers["User-Agent"]!! } }

    init {
        // Readies the app's WebView for the site, as soon as the source loads
        scope.launch { runCatching { webViewPatches.await() } }
    }

    override fun OkHttpClient.Builder.configureClient() = rateLimit(2) { !it.encodedPath.endsWith(COVER_NAME) }
        .addInterceptor { chain ->
            runBlocking { webViewPatches.await() }
            chain.proceed(chain.request())
        }
        .addInterceptor(::readerPage)

    override suspend fun getPopularMangaList(page: Int): MangasPage = catalogue(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val token = client.get("$baseUrl/", Fetch.DOCUMENT).asJsoup().selectFirst("meta[csrf-token]")!!.attr("csrf-token")
        val form = FormBody.Builder().add("csrf_home", token).build()
        val updates = client.post("$baseUrl/dist/sakura/models/home/__.home_ultimo.php", ajaxHeaders().build(), Fetch.XHR, form)
            .parseAs<List<UpdateDto>>()
        return MangasPage(updates.map { it.toSManga(baseUrl) }, false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = catalogue(page, query, filters)

    // The catalogue's token lasts as long as the site's session
    @Volatile private var catalogueToken = ""

    private suspend fun catalogue(page: Int, query: String, filters: FilterList): MangasPage {
        if (page == 1) catalogueToken = cataloguePage().selectFirst("meta[name=csrf-token]")!!.attr("content")
        val form = FormBody.Builder().apply {
            add("search", query)
            filters.filterIsInstance<TagFilter>().flatMap { it.state }.forEach {
                if (it.isIncluded()) add("tags[]", it.name)
                if (it.isExcluded()) add("excludeTags[]", it.name)
            }
            add("order", (filters.firstInstanceOrNull<SortFilter>() ?: SortFilter()).value)
            add("demography", filters.firstInstanceOrNull<DemographyFilter>()?.value.orEmpty())
            add("classification", filters.firstInstanceOrNull<ClassificationFilter>()?.value.orEmpty())
            add("status", filters.firstInstanceOrNull<StatusFilter>()?.value.orEmpty())
            add("author", filters.firstInstanceOrNull<AuthorFilter>()?.state.orEmpty())
            add("offset", ((page - 1) * PAGE_SIZE).toString())
            add("limit", PAGE_SIZE.toString())
        }.build()
        val headers = ajaxHeaders().set("X-CSRF-Token", catalogueToken).build()
        val catalogue = client.post("$baseUrl/dist/sakura/models/obras/obras__buscar.php", headers, Fetch.XHR.from("$baseUrl/obras/"), form)
            .parseAs<PayloadDto>().decode().parseAs<CatalogueDto>()
        return MangasPage(catalogue.data.map { it.toSManga(baseUrl) }, catalogue.hasMore)
    }

    private suspend fun cataloguePage(): Document = client.get("$baseUrl/obras/", Fetch.DOCUMENT).asJsoup()

    private fun ajaxHeaders() = headersBuilder()
        .set("Accept", "application/json, text/javascript, */*; q=0.01")
        .set("X-Requested-With", "XMLHttpRequest")

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "obras") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return getMangaUpdate(SManga(url = "/obras/$slug", title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val series = pages.read(getMangaUrl(manga), "series.js", fetchChapters.toString())
        return SMangaUpdate(
            series.toSManga(manga.url),
            if (fetchChapters) series.toChapters(chapters) else chapters,
        )
    }

    private fun Document.toSManga(path: String): SManga {
        // The page names none for a series that is for everyone
        val classification = selectFirst("#classificacao")!!.textOrNull() ?: "Livre"
        return SManga(
            url = path,
            title = selectFirst(".h1-titulo")!!.text(),
            thumbnailUrl = "$baseUrl$path/$COVER_NAME",
            author = selectFirst(".autor")?.textOrNull(),
            status = when (selectFirst("#status")!!.text()) {
                "Em andamento" -> SManga.Status.ONGOING
                "Concluído", "Finalizado" -> SManga.Status.COMPLETED
                "Hiato" -> SManga.Status.ON_HIATUS
                "Cancelado" -> SManga.Status.CANCELLED
                else -> SManga.Status.UNKNOWN
            },
            contentRating = when (classification) {
                "Livre" -> SManga.ContentRating.Everyone
                "Sugestivo" -> SManga.ContentRating.Teen
                "Erótico" -> SManga.ContentRating.Mature
                "Pornográfico" -> SManga.ContentRating.Adults
                else -> null
            },
            rating = RATING_REGEX.find(selectFirst(".nota")?.text().orEmpty())?.destructured?.let { (value, votes) ->
                SManga.Rating.of(value.toDouble(), 10, votes.parseCount())
            },
            // Its own text: a link to shorten it comes after
            description = selectFirst(".sinopse")?.textNodes()?.joinToString("") { it.wholeText }?.trim()?.escapeMarkdown(),
            genres = select(".generos a").map { it.text() },
            externalLinks = listOf(
                SManga.ExternalLink(selectFirst("#publisher-name")!!.text(), selectFirst("#publisher-link[href^=http]")?.attr("href")),
            ),
            extraInfo = listOf(
                SManga.ExtraInfo("Ano", selectFirst("#ano")?.text()),
                SManga.ExtraInfo("Demografia", selectFirst("#demografia")?.text()),
                SManga.ExtraInfo("Classificação", classification),
            ),
            stats = SManga.Stats(
                views = selectFirst(".views")?.text()?.parseCount(),
                followers = selectFirst(".follows")?.text()?.parseCount(),
            ),
            memo = buildJsonObject {
                put("related", select(".related-item").map { SeriesDto(it.text(), it.absUrl("href").substringAfterLast('/')) }.toJsonElement())
            },
        )
    }

    // A chapter with several versions has a row naming it, then one row for each version
    private fun Document.toChapters(known: List<SChapter>): List<SChapter> {
        // The site gives an age, which says less and less as the chapter gets older
        val knownDates = known.associate { it.url to it.dateUpload }
        return select(".chapter-group").flatMap { group ->
            val name = group.selectFirst(".title-text")!!.text()
            group.select(".chapter-item[data-url]").map { it.toSChapter(name, knownDates) }
        }
    }

    private fun Element.toSChapter(label: String, knownDates: Map<String, Long>): SChapter {
        val path = attr("data-url").toHttpUrl().encodedPath
        return SChapter(
            url = path,
            name = listOfNotNull(label, selectFirst(".subtitle-text")?.textOrNull()).joinToString(" - "),
            number = label.substringAfter(' ').toDoubleOrNull() ?: Double.NaN,
            scanlators = select(".contributors [data-full-name]").map { it.attr("data-full-name") },
            dateUpload = knownDates[path]?.takeIf { it > 0 } ?: parseAge(selectFirst(".meta-info:has(.bi-clock)")!!.text()),
            stats = SChapter.Stats(
                views = selectFirst(".meta-info:has(.bi-eye)")?.text()?.parseCount(),
                likes = selectFirst(".meta-info:has(.bi-heart)")?.text()?.parseCount(),
            ),
        )
    }

    // "Há 3 dias"
    private fun parseAge(age: String): Long {
        val (count, unit) = AGE_REGEX.find(age.lowercase())?.destructured ?: return 0L
        return ZonedDateTime.now().minus(count.toLong(), AGE_UNITS.getValue(unit)).toInstant().toEpochMilli()
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = manga.memo["related"]?.parseAs<List<SeriesDto>>().orEmpty().map { it.toSManga(baseUrl) }

    override suspend fun getPageList(chapter: SChapter): List<Page> = List(session(chapter.url).pageCount()) {
        Page(it, imageUrl = "http://$PAGE_HOST${chapter.url}#$it")
    }

    private val sessions = object : LruCache<String, ReaderSession>(2) {
        override fun entryRemoved(evicted: Boolean, key: String, oldValue: ReaderSession, newValue: ReaderSession?) = oldValue.close()
    }

    @Synchronized
    private fun session(path: String): ReaderSession = sessions[path]?.takeUnless { it.isClosed }
        ?: ReaderSession(scope, pages, baseUrl + path).also { sessions.put(path, it) }

    private fun readerPage(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != PAGE_HOST) return chain.proceed(request)
        val image = try {
            runBlocking { session(request.url.encodedPath).page(request.url.fragment!!.toInt(), chain.call()) }
        } catch (e: Exception) {
            // An interceptor may only throw IOException
            throw e as? IOException ?: IOException(e)
        }
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(image.toResponseBody())
            .build()
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement {
        val page = cataloguePage()
        return TagsDto(
            genres = page.select("#generos-badges .genre-chip").eachAttr("data-value"),
            themes = page.select("#temas-badges .genre-chip").eachAttr("data-value"),
        ).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val tags = data?.parseAs<TagsDto>()
        return FilterList(
            listOfNotNull(
                SortFilter(),
                DemographyFilter(),
                ClassificationFilter(),
                StatusFilter(),
                AuthorFilter(),
                tags?.let { TagFilter("Gêneros", it.genres) },
                tags?.let { TagFilter("Temas", it.themes) },
            ),
        )
    }

    companion object {
        private const val PAGE_SIZE = 30

        private const val PAGE_HOST = "sakuramangas.pages"

        // "9.8 (1.6k)", but not "0.0 (0)", which has no votes
        private val RATING_REGEX = Regex("""([\d.]+) \(([1-9].*)\)""")

        private val AGE_UNITS = mapOf(
            "segundo" to ChronoUnit.SECONDS,
            "minuto" to ChronoUnit.MINUTES,
            "hora" to ChronoUnit.HOURS,
            "dia" to ChronoUnit.DAYS,
            "semana" to ChronoUnit.WEEKS,
            "mês" to ChronoUnit.MONTHS,
            "meses" to ChronoUnit.MONTHS,
            "ano" to ChronoUnit.YEARS,
        )

        private val AGE_REGEX = Regex("""(\d+) (${AGE_UNITS.keys.joinToString("|")})""")
    }
}
