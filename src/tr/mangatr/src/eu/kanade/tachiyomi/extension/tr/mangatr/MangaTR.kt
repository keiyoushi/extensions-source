package eu.kanade.tachiyomi.extension.tr.mangatr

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
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.runWebView
import keiyoushi.utils.sha256
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.toJsonString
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
import java.util.UUID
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
            val cards = client.get(url, Fetch.DOCUMENT).asJsoup()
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
        val cards = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = cards.mangaCards("div.media-card", ".media-card__badge", "a.media-card__title", "img.media-card__cover")
        return MangasPage(mangas, cards.hasNextPage(page))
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
        // The series list's address starts with "manga-" too
        if (document.selectFirst("h1.bento-hero-title") == null) return null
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
        val translationStatus = infoRow("Çeviri")
        val genres = select(".bento-hero-genres a").map { it.text() }
        val votes = selectFirst(".js-vote-count-text")?.text()?.parseCount()
        return SManga(
            url = url,
            title = selectFirst("h1.bento-hero-title")!!.text(),
            thumbnailUrl = selectFirst(".poster-card__image")?.absUrl("src"),
            author = infoRow("Yazar"),
            artist = infoRow("Sanatçı"),
            genres = genres,
            description = MarkdownDescription.Builder()
                .description(selectFirst("#manga-desc-content"))
                .build(),
            altTitles = selectFirst("h1.bento-hero-title + div:not(.bento-hero-meta)")?.wholeText().orEmpty()
                .split(ALT_TITLE_SEPARATOR),
            rating = votes?.takeIf { it > 0 }?.let { SManga.Rating.of(ratingBox("Ortalama")?.substringBefore("/")?.trim()?.toDoubleOrNull(), 5, it) },
            stats = SManga.Stats(
                views = ratingBox("Görüntülenme")?.parseCount(),
                followers = infoRow("Listesinde")?.parseCount(),
            ),
            extraInfo = listOf(
                SManga.ExtraInfo("Tarih", infoRow("Tarih")),
                SManga.ExtraInfo("Çeviri", translationStatus),
            ),
            originalLanguage = when {
                "Manhwa" in genres -> "ko"
                "Manhua" in genres -> "zh"
                infoRow("Türü") == "Manga" -> "ja"
                else -> null
            },
            status = when {
                translationStatus?.contains("Bırakıldı") == true -> SManga.Status.DROPPED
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

    private fun Document.ratingBox(label: String): String? = selectFirst(".rating-summary__box:contains($label) strong")?.textOrNull()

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
            chapters += cards.flatMap(::chaptersFromCard)
            val batch = if (offset == 0) FIRST_BATCH else BATCH
            // Only the first and last responses carry the flag
            val more = page.selectFirst("#has-more-chapters")?.attr("value")?.let { it == "1" } ?: (cards.size >= batch)
            if (cards.isEmpty() || !more) break
            offset += batch
        }
        return chapters.distinctBy { it.url }
    }

    // Stored urls keep the href's query (?fs_done=1), as earlier versions stored them
    private fun chaptersFromCard(card: Element): List<SChapter> {
        val link = card.selectFirst("a.bento-ep-title-link")!!
        val number = link.selectFirst(".bento-ep-chapter-num")?.text()?.removeSuffix(".")
        // A chapter with several uploads has a row for each, the title links to the first
        val uploads = card.select(".bento-ep-translation-row").ifEmpty { listOf(card) }
        return uploads.mapIndexed { index, upload ->
            val uploadLink = if (index == 0) link else upload.selectFirst("a.bento-ep-group-link")!!
            val subtitle = upload.selectFirst(".bento-ep-subtitle, .bento-ep-row-name")?.textOrNull()?.removePrefix("└ ")
            SChapter(
                url = getUrlWithoutDomain(uploadLink.absUrl("href")),
                name = listOfNotNull(number?.let { "Bölüm $it" }, subtitle).joinToString(" - ").ifEmpty { link.text() },
                number = number?.toDoubleOrNull() ?: Double.NaN,
                dateUpload = parseRelativeDate(upload.selectFirst(".bento-ep-meta-time")?.text()),
                // Green dropdown entries are the translation groups, purple ones the uploading member
                scanlators = upload.select(".chapter-dropdown-content .dropdown-item-yesil")
                    .map { it.text() }
                    .ifEmpty { listOfNotNull(upload.selectFirst(".chapter-dropdown-group-name")?.textOrNull()) }
                    .distinct(),
                stats = SChapter.Stats(views = upload.selectFirst(".bento-ep-meta-views")?.text()?.parseCount()),
            )
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val document = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()
        val ref = document.selectFirst("[data-ui-slot=frames]")?.attr("data-ui-ref")
            ?: throw Exception(if (document.selectFirst("h2.mtr-auth-title, div#uyari") != null) LOGIN_REQUIRED else SITE_CHANGED)
        // The site's reader asks for another script when an answer doesn't fit
        return (0 until MAX_ATTEMPTS).firstNotNullOfOrNull { misses ->
            val body = FramesRequestDto(ref, misses).toJsonRequestBody()
            val frames = client.post("$baseUrl/app/manga/api/ui-sync.php?m=open", ajaxHeaders, Fetch.XHR.from(chapterUrl), body)
                .parseAs<FramesDto>()
            frames.pages(ref, measure(frames.script))
        } ?: throw Exception(SITE_CHANGED)
    }

    // The site's reader loads its images with fetch()
    override fun getImageRequest(page: Page): Request = super.getImageRequest(page).newBuilder()
        .fetch(Fetch.XHR)
        .build()

    /** Runs [script] as the site's reader does: on a hidden element's shadow root. It measures a layout. */
    private suspend fun measure(script: String): String {
        val bridge = "b" + UUID.randomUUID().toString().replace("-", "")
        return runWebView {
            userAgent = headers["User-Agent"]!!
            webMessageBridge(bridge, setOf(baseUrl)) { resolve(it) }
            onPageFinished {
                evaluateJs(
                    """
                    (async () => {
                        const host = document.createElement('div');
                        host.style.cssText = 'position:fixed;left:0;top:0;width:0;height:0;overflow:hidden;visibility:hidden;pointer-events:none';
                        document.documentElement.appendChild(host);
                        return String(await new Function('h', ${script.toJsonString()})(host.attachShadow({ mode: 'closed' })));
                    })().catch(() => '').then(answer => $bridge.postMessage(answer));
                    """.trimIndent(),
                )
            }
            loadData(baseUrl, "<!DOCTYPE html>")
        }
    }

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
                        .header("X-Requested-With", "XMLHttpRequest")
                        .fetch(Fetch.XHR.from(request.url))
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

        // Some series have only runs of spaces between their names
        private val ALT_TITLE_SEPARATOR = Regex("""[,;]|\s{2,}""")
        private val RELATIVE_DATE_REGEX = Regex("""(\d+)\s*([a-zçğıöşü]+)""")
        private val CHALLENGE_REGEX = Regex("""challenge:\s*"([^"]+)"""")
        private val CHAPTER_URL_REGEX = Regex("""id-\d+-read-(.+)-chapter-[^/]+\.html""")
        private const val LOGIN_REQUIRED = "Bu bölümü okuyabilmek için WebView üzerinden üye girişi yapmanız gerekmektedir."
        private const val SITE_CHANGED = "Site yapısı değişmiş; eklentinin güncellenmesi gerekiyor."
        private const val IMAGE_HOST = "image.mngtr.site"

        // Sum of --mdx-white and --mdx-black in the site's stylesheet, which its script signs with
        private const val SIGNATURE_SEED = 111111
        private const val FIRST_BATCH = 20
        private const val BATCH = 100
        private const val MAX_ATTEMPTS = 3
    }
}
