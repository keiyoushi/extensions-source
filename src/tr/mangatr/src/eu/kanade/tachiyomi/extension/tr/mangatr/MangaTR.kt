package eu.kanade.tachiyomi.extension.tr.mangatr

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.time.Clock

@Source
abstract class MangaTR : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(::verifyChallengeInterceptor)
        addInterceptor(ImageInterceptor())
        addInterceptor(DDoSGuardInterceptor(network.client))
        rateLimit(10) { it.host == IMAGE_HOST }
        rateLimit(2)
    }

    private val ajaxHeaders get() = headersBuilder()
        .set("X-Requested-With", "XMLHttpRequest")
        .build()

    // The site reads sort_type the other way round for views and last_update: ASC is most viewed / newest first
    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(page, "$baseUrl/manga-list-sayfala.html?sort=views&sort_type=ASC&page=$page&listType=pagination")

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(page, "$baseUrl/manga-list-sayfala.html?sort=last_update&sort_type=ASC&page=$page&listType=pagination")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val url = "$baseUrl/arama.html".toHttpUrl().newBuilder()
                .addQueryParameter("icerik", query)
                .addQueryParameter("page", page.toString())
                .build()
            val cards = getCards(url)
            val mangas = cards.mangaCards("div.arama-card", ".arama-badge", "a.arama-card__title", "img.arama-card__cover")
            return MangasPage(mangas, cards.hasNextPage(page))
        }

        val url = "$baseUrl/manga-list-sayfala.html".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("listType", "pagination")

        filters.forEach { filter ->
            when (filter) {
                is SortFilter -> url.addQueryParameter("sort", filter.toUriPart())
                is SortDirectionFilter -> url.addQueryParameter("sort_type", filter.toUriPart())
                is GenreFilter -> filter.toUriPart().takeIf { it.isNotEmpty() }?.let { url.addQueryParameter("tur", it) }
                is StatusFilter -> filter.toUriPart().takeIf { it.isNotEmpty() }?.let { url.addQueryParameter("durum", it) }
                is TranslationStatusFilter -> filter.toUriPart().takeIf { it.isNotEmpty() }?.let { url.addQueryParameter("ceviri", it) }
                is AgeFilter -> filter.toUriPart().takeIf { it.isNotEmpty() }?.let { url.addQueryParameter("yas", it) }
                is ContentTypeFilter -> filter.toUriPart().takeIf { it.isNotEmpty() }?.let { url.addQueryParameter("icerik", it) }
                else -> {}
            }
        }

        return getMangaList(page, url.build())
    }

    private suspend fun getMangaList(page: Int, url: HttpUrl): MangasPage {
        val cards = getCards(url)
        val mangas = cards.mangaCards("div.media-card", ".media-card__badge", "a.media-card__title", "img.media-card__cover")
        return MangasPage(mangas, cards.hasNextPage(page))
    }

    private suspend fun getCards(url: HttpUrl): Document {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        // Pages without results have no card list to load
        if (document.selectFirst("#mtr15-cat-root") == null) return document
        val reader = document.reader15()
        val response = client.post("$baseUrl/app/manga/api/reader15-cat-data.php", ajaxHeaders, Fetch.XHR.from(url), reader.cardsBody())
        return Jsoup.parseBodyFragment(reader.decodeCards(response.body.bytes()), "$baseUrl/")
    }

    private fun Document.reader15(): Reader15 {
        val script = selectFirst("script:containsData(MTR15_)")?.data()
        val ticket = script?.let(TICKET_REGEX::find)?.groupValues?.get(1)
        val sid = script?.let(SID_REGEX::find)?.groupValues?.get(1)
        if (ticket == null || sid == null) throw Exception(SITE_CHANGED)
        return Reader15(ticket, sid)
    }

    private suspend fun getMangaList(page: Int, url: String) = getMangaList(page, url.toHttpUrl())

    private fun Document.mangaCards(card: String, badge: String, title: String, cover: String): List<SManga> = select(card)
        .filterNot { it.selectFirst(badge)?.text()?.lowercase(Locale.ROOT)?.isExcludedType() == true }
        .mapNotNull { element ->
            // Skips the nameless placeholder series ("manga-.html") the site keeps for misfiled uploads
            val link = element.selectFirst(title)?.takeIf { it.text().isNotBlank() } ?: return@mapNotNull null
            SManga(
                url = link.absUrl("href").toHttpUrl().encodedPath,
                title = link.text(),
                thumbnailUrl = element.selectFirst(cover)?.absUrl("src"),
            )
        }

    private fun String.isExcludedType() = contains("novel") || contains("anime")

    private fun Document.hasNextPage(currentPage: Int) = select("a[href*=page=]").any {
        val pageNum = it.absUrl("href").toHttpUrlOrNull()?.queryParameter("page")?.toIntOrNull()
        pageNum != null && pageNum > currentPage
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        SortFilter(),
        SortDirectionFilter(),
        GenreFilter(),
        StatusFilter(),
        TranslationStatusFilter(),
        AgeFilter(),
        ContentTypeFilter(),
    )

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host && url.host != "www.${baseUrl.toHttpUrl().host}") return null
        val segment = url.pathSegments.singleOrNull() ?: return null
        // A chapter link (id-1-read-<slug>-chapter-2.html) leads to its series page
        val path = CHAPTER_URL_REGEX.matchEntire(segment)?.let { "manga-${it.groupValues[1]}.html" } ?: segment
        if (!path.startsWith("manga-") || !path.endsWith(".html")) return null

        val document = client.get("$baseUrl/$path", Fetch.DOCUMENT).asJsoup()
        return document.mangaDetails("/$path").apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val url = getMangaUrl(manga)
        return SMangaUpdate(
            manga = { client.get(url, Fetch.DOCUMENT).asJsoup().mangaDetails(manga.url) },
            chapters = { if (fetchChapters) getChapterList(url.toHttpUrl()) else chapters },
        )
    }

    private fun Document.mangaDetails(url: String): SManga {
        val statusText = infoRow("Durum")?.lowercase(Locale.ROOT)
        return SManga(
            url = url,
            title = selectFirst("h1.bento-hero-title")!!.text(),
            thumbnailUrl = selectFirst(".poster-card__image")?.absUrl("src"),
            author = infoRow("Yazar"),
            artist = infoRow("Sanatçı"),
            genres = select(".bento-hero-genres a").map { it.text() },
            description = MarkdownDescription.Builder()
                .description(selectFirst("#manga-desc-content"))
                .field("Alternatif İsimler", selectFirst("h1.bento-hero-title + div:not(.bento-hero-meta)")?.textOrNull())
                .build(),
            status = when {
                statusText == null -> SManga.Status.UNKNOWN
                statusText.contains("devam") -> SManga.Status.ONGOING
                statusText.contains("tamamlan") -> SManga.Status.COMPLETED
                statusText.contains("bırak") || statusText.contains("iptal") -> SManga.Status.CANCELLED
                statusText.contains("askı") -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
        )
    }

    private fun Document.infoRow(label: String): String? = selectFirst(".bento-info-row:has(.bento-info-label:contains($label)) .bento-info-value")?.textOrNull()

    // The endpoint the series page itself fills and extends its chapter list with
    private suspend fun getChapterList(url: HttpUrl): List<SChapter> {
        val slug = url.pathSegments.last().removePrefix("manga-").removeSuffix(".html")
        val chapters = mutableListOf<SChapter>()
        var offset = 0
        while (true) {
            val timestamp = Clock.System.now().epochSeconds
            val body = FormBody.Builder()
                .add("manga", slug)
                .add("tur", "")
                .add("offset", offset.toString())
                .add("_t", timestamp.toString())
                .add("_sig", "${slug}_${SIGNATURE_SEED}_$timestamp".sha256().toHexString())
                .build()
            val page = client.post("$baseUrl/cek/fetch_pages_manga.php", ajaxHeaders, Fetch.XHR.from(url), body)
                .use { Jsoup.parse(it.body.byteStream(), null, "$baseUrl/") }

            val cards = page.select("article.bento-ep-card")
            if (offset == 0 && cards.isEmpty() && page.selectFirst(".empty-state:contains(Türkçe basım)") != null) {
                throw Exception("Türkçe basımı olduğu için bu seri sitede yayımlanmıyor")
            }
            chapters += cards.map(::chapterFromElement)
            val batch = if (offset == 0) FIRST_BATCH else BATCH
            // Only the first and last responses carry the flag
            val more = page.selectFirst("#has-more-chapters")?.attr("value")?.let { it == "1" } ?: (cards.size >= batch)
            if (cards.isEmpty() || !more) break
            offset += batch
        }
        return chapters.distinctBy { it.url }
    }

    // Stored urls keep the href's query (?fs_done=1), as earlier versions stored them
    private fun chapterFromElement(element: Element): SChapter = SChapter.create().apply {
        val link = element.selectFirst("a.bento-ep-title-link")!!
        setUrlWithoutDomain(link.absUrl("href"))
        val number = link.selectFirst(".bento-ep-chapter-num")?.text()?.removeSuffix(".")
        val subtitle = element.selectFirst(".bento-ep-subtitle")?.textOrNull()
        name = listOfNotNull(number?.let { "Bölüm $it" }, subtitle).joinToString(" - ").ifEmpty { link.text() }
        dateUpload = parseRelativeDate(element.selectFirst(".bento-ep-meta-time")?.text())
        // Green dropdown entries are the translation groups, purple ones the uploading member
        scanlators = element.select(".chapter-dropdown-content .dropdown-item-yesil")
            .map { it.text() }
            .ifEmpty { listOfNotNull(element.selectFirst(".chapter-dropdown-group-name")?.textOrNull()) }
            .distinct()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val pages = document.select(".chapter-content [data-page-index]")
        if (pages.isEmpty() && document.selectFirst("h2.mtr-auth-title, div#uyari") != null) throw Exception(LOGIN_REQUIRED)
        val tickets = document.readerTickets()
        val sid = document.readerSid()
        return List(pages.size) { index -> Page(index, url = "${document.location()}#${tickets[index / PANEL_SIZE]}:$sid") }
    }

    override suspend fun getImageUrl(page: Page): String {
        val pageUrl = page.url.toHttpUrl()
        val chapterUrl = pageUrl.newBuilder().fragment(null).build()
        val (ticket, sid) = pageUrl.fragment!!.split(':')
        val (usedTicket, panels) = getPanels(chapterUrl, ticket, sid, page.index / PANEL_SIZE)
        val panel = panels.first { it.index == page.index }
        return "${panel.url}#${ImageInterceptor.ImageKey(panel, usedTicket).toFragment()}"
    }

    override fun getImageRequest(page: Page): Request = super.getImageRequest(page).newBuilder()
        .fetch(Fetch.XHR.from(page.url))
        .build()

    // Panels by the ticket the page list holds, with the ticket that fetched them
    private val panels = object : LinkedHashMap<String, Pair<String, List<Reader15.Panel>>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, List<Reader15.Panel>>>) = size > MAX_PANELS
    }

    private val panelLock = Mutex()

    private suspend fun getPanels(chapterUrl: HttpUrl, ticket: String, sid: String, group: Int): Pair<String, List<Reader15.Panel>> = panelLock.withLock {
        panels[ticket]?.let { return it }
        val result = fetchPanels(chapterUrl, ticket, sid)?.let { ticket to it }
            ?: run {
                // A page list from the app's cache holds tickets that have expired since
                val document = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()
                val freshTicket = document.readerTickets()[group]
                freshTicket to (fetchPanels(chapterUrl, freshTicket, document.readerSid()) ?: throw Exception(PAGE_FAILED))
            }
        result.also { panels[ticket] = it }
    }

    private suspend fun fetchPanels(chapterUrl: HttpUrl, ticket: String, sid: String): List<Reader15.Panel>? {
        val reader = Reader15(ticket, sid)
        client.post("$baseUrl/reader/panel/", ajaxHeaders, Fetch.XHR.from(chapterUrl), reader.panelBody(), ensureSuccess = false).use { response ->
            if (response.code == 403) return null
            if (!response.isSuccessful) throw HttpException(response.code)
            return reader.decodePanels(response.body.bytes())
        }
    }

    private fun Document.readerTickets(): List<String> = TICKETS_REGEX.find(selectFirst("script:containsData(MTR15_TICKETS)")!!.data())!!.groupValues[1].parseAs()

    private fun Document.readerSid(): String = SID_REGEX.find(selectFirst("script:containsData(MTR15_SID)")!!.data())!!.groupValues[1]

    private fun verifyChallengeInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)

        if (response.code == 200 && response.header("Content-Type")?.contains("text/html") == true) {
            val bodyString = response.peekBody(2048).string()

            if (bodyString.contains("/cek/verify.php")) {
                val challenge = CHALLENGE_REGEX.find(bodyString)?.groupValues?.get(1)
                if (challenge != null) {
                    response.close()
                    val verifyUrl = request.url.newBuilder().encodedPath("/cek/verify.php").build()
                    val verifyRequest = request.newBuilder()
                        .url(verifyUrl)
                        .post(ChallengeRequestDto(challenge).toJsonRequestBody())
                        .header("Accept", "application/json")
                        .header("Referer", request.url.toString())
                        .header("X-Requested-With", "XMLHttpRequest")
                        .fetch(Fetch.XHR)
                        .build()

                    network.client.newCall(verifyRequest).execute().close()
                    return chain.proceed(request)
                }
            }
        }
        return response
    }

    // Ages are shown compactly ("6y", "3a", "2h"); older markup spelled them out ("3 gün önce")
    private fun parseRelativeDate(dateString: String?): Long {
        val match = dateString?.lowercase(TURKISH)?.let(RELATIVE_DATE_REGEX::find) ?: return 0L
        val number = match.groupValues[1].toLong()
        val unitText = match.groupValues[2]
        val unit = when {
            unitText.startsWith("sn") || unitText.startsWith("san") -> ChronoUnit.SECONDS
            unitText == "d" || unitText.startsWith("dk") || unitText.startsWith("dak") -> ChronoUnit.MINUTES
            unitText == "s" || unitText.startsWith("sa") -> ChronoUnit.HOURS
            unitText.startsWith("g") -> ChronoUnit.DAYS
            unitText.startsWith("h") -> ChronoUnit.WEEKS
            unitText.startsWith("a") -> ChronoUnit.MONTHS
            unitText.startsWith("y") -> ChronoUnit.YEARS
            else -> return 0L
        }
        return ZonedDateTime.now().minus(number, unit).toInstant().toEpochMilli()
    }

    companion object {
        private val TURKISH = Locale.forLanguageTag("tr")
        private val RELATIVE_DATE_REGEX = Regex("""(\d+)\s*([a-zçğıöşü]+)""")
        private val CHALLENGE_REGEX = Regex("""challenge:\s*"([^"]+)"""")
        private val CHAPTER_URL_REGEX = Regex("""id-\d+-read-(.+)-chapter-[^/]+\.html""")
        private val TICKET_REGEX = Regex("""MTR15_[A-Z]+_T = "([^"]+)"""")
        private val TICKETS_REGEX = Regex("""MTR15_TICKETS = (\[[^\]]*])""")
        private val SID_REGEX = Regex("""MTR15_(?:[A-Z]+_)?SID = "([^"]+)"""")
        private const val LOGIN_REQUIRED = "Bu bölümü okuyabilmek için WebView üzerinden üye girişi yapmanız gerekmektedir."
        private const val SITE_CHANGED = "Site yapısı değişmiş; eklentinin güncellenmesi gerekiyor."
        private const val PAGE_FAILED = "Sayfa yüklenemedi; bölümü yeniden açıp tekrar deneyin."
        private const val IMAGE_HOST = "image.mngtr.site"

        // Sum of --mdx-white and --mdx-black in the site's stylesheet, which its script signs with
        private const val SIGNATURE_SEED = 111111
        private const val FIRST_BATCH = 20
        private const val BATCH = 100
        private const val PANEL_SIZE = 3
        private const val MAX_PANELS = 64
    }
}
