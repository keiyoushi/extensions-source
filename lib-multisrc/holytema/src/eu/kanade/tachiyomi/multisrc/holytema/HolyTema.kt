package eu.kanade.tachiyomi.multisrc.holytema

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.call
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.aesCtr
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.hmacSha256
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.select.Elements
import java.io.IOException
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.io.encoding.Base64
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.time.TimeMark
import kotlin.time.TimeSource

abstract class HolyTema : KeiSource() {

    private val ajaxUrl get() = "$baseUrl/wp-admin/admin-ajax.php"

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::pageInterceptor)

    override suspend fun getPopularMangaList(page: Int) = getArchive(page, sort = "pop_all")

    override suspend fun getLatestMangaList(page: Int) = getArchive(page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getArchive(
        page,
        query,
        filters.firstInstanceOrNull<SortFilter>()?.selected ?: "latest",
        filters.firstInstanceOrNull<TypeFilter>()?.checked.orEmpty(),
        filters.firstInstanceOrNull<StatusFilter>()?.checked.orEmpty(),
        filters.firstInstanceOrNull<GenreFilter>()?.checked.orEmpty(),
    )

    private suspend fun getArchive(
        page: Int,
        query: String = "",
        sort: String = "latest",
        types: List<String> = emptyList(),
        statuses: List<String> = emptyList(),
        genres: List<String> = emptyList(),
    ): MangasPage {
        val form = FormBody.Builder()
            .add("action", "filter_manga_archive")
            .add("search", query.trim())
            .add("sort", sort)
            .add("paged", page.toString())
            .apply {
                // The fourth type is novels, which are text only
                types.ifEmpty { listOf("manhwa", "manga", "manhua") }.forEach { add("types[]", it) }
                statuses.forEach { add("statuses[]", it) }
                genres.forEach { add("genres[]", it) }
            }
            .build()
        val archive = client.post(ajaxUrl, Fetch.XHR.from("$baseUrl/manga/"), form).parseAs<AjaxDto<ArchiveDto>>().data
        return MangasPage(Jsoup.parseBodyFragment(archive.content, baseUrl).select(".manga-card-v2").toSMangas(), archive.hasNextPage)
    }

    private fun Elements.toSMangas() = filter { it.selectFirst(".mc-badge-novel") == null }.map { card ->
        val link = card.selectFirst(".mc-title a")!!
        SManga(
            url = "/manga/${link.absUrl("href").toHttpUrl().pathSegments[1]}/",
            title = link.text(),
            thumbnailUrl = card.selectFirst(".mc-image-box img")?.absUrl("src"),
        )
    }

    // Genre and type links; series and chapter links go to getMangaByUrl
    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        val (section, slug) = url.sitePath ?: return MangasPage(emptyList(), false)
        return when {
            section == "genre" -> getArchive(page, genres = listOf(slug))
            section == "webtoon" -> getArchive(page, types = listOf("manhwa"))
            section == "manhua" -> getArchive(page, types = listOf("manhua"))
            section == "manga" && slug.isEmpty() -> getArchive(page)
            else -> super.getMangasByUrl(url, page)
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val (section, slug) = url.sitePath ?: return null
        if (section != "manga" || slug.isEmpty()) return null
        return getMangaUpdate(SManga(url = "/manga/$slug/", title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    private val HttpUrl.sitePath get() = pathSegments.takeIf { host.removePrefix("www.") == baseUrl.toHttpUrl().host }
        ?.let { it[0] to it.getOrElse(1) { "" } }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = getSeries(manga)
        return SMangaUpdate(document.toSManga(manga), document.toSChapters())
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = getSeries(manga).select(".hs-similar .manga-card-v2").toSMangas()

    private suspend fun getSeries(manga: SManga) = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

    private fun Document.toSManga(manga: SManga): SManga {
        val title = selectFirst("h1.hs-title")!!.text()
        val type = info("Tür")
        val badge = selectFirst(".hs-badge")?.text()?.lowercase(TURKISH).orEmpty()
        val votes = selectFirst(".vote-count")?.count()
        return SManga(
            url = manga.url,
            title = title,
            altTitles = selectFirst(".hs-subtitle")?.text().orEmpty().split(", ").filter { it.isNotEmpty() && it != title },
            // Holy Scans shows guests a padlock instead of its covers
            thumbnailUrl = selectFirst(".hs-cover img:not([src$=locked-cover.png])")?.absUrl("src") ?: manga.thumbnailUrl,
            author = info("Yazar"),
            artist = info("Çizer"),
            status = when {
                "bırakıl" in badge -> SManga.Status.DROPPED
                "sezon finali" in badge -> SManga.Status.ON_HIATUS
                selectFirst(".hs-pill.completed") != null -> SManga.Status.COMPLETED
                selectFirst(".hs-pill.ongoing") != null -> SManga.Status.ONGOING
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = when (type) {
                "Webtoon" -> "ko"
                else -> comicTypeLanguage(type)
            },
            contentRating = selectFirst("[id$=AdultPopup]")?.let { SManga.ContentRating.Adults },
            rating = votes?.takeIf { it > 0 }?.let { SManga.Rating.of(selectFirst(".rating-val")?.text()?.toDoubleOrNull(), max = 5, votes = it) },
            // The summary ends with the site's own advertising, under its own heading
            description = MarkdownDescription.Builder()
                .description(selectFirst(".hs-summary-content")?.apply { select("h3, h3 ~ *").remove() })
                .build(),
            genres = listOfNotNull(type) + select(".hs-genres a").eachText(),
            extraInfo = listOf(SManga.ExtraInfo("Çıkış Yılı", info("Çıkış Yılı"))),
            stats = SManga.Stats(views = stat("Görüntülenme"), followers = stat("Kütüphane")),
        )
    }

    private fun Document.info(label: String) = selectFirst(".hs-info-row > .lbl:contains($label) + *")?.textOrNull()

    private fun Document.stat(label: String) = selectFirst(".hs-stat-row > .lbl:contains($label) + *")?.count()

    // Numbers are written 52.144
    private fun Element.count() = text().filter(Char::isDigit).toLongOrNull()

    private fun Document.toSChapters(): List<SChapter> {
        val membersOnly = selectFirst("[id$=-private-overlay]") != null
        val chapters = select("#manga-chapter-list .ch-list-item")
        // The page tells when the oldest locked chapter opens to everyone
        val opening = OPENING_DATE.tryParseDateTime(selectFirst(".hs-cd-date")?.text(), ISTANBUL)
        val nextOpening = chapters.lastOrNull { it.hasClass("ch-locked") }.takeIf { opening > 0 }
        return chapters.map { chapter ->
            SChapter(
                url = chapter.absUrl("href").toHttpUrl().pathSegments.joinToString("/", "/"),
                name = chapter.selectFirst(".ch-title")!!.ownText(),
                dateUpload = parseRelativeDate(chapter.selectFirst(".ch-date")?.text()),
                thumbnail = chapter.selectFirst("img.ch-thumb")?.let { SChapter.Thumbnail(it.absUrl("src")) },
                contentAccess = when {
                    membersOnly -> SChapter.ContentAccess.Locked
                    chapter === nextOpening -> SChapter.ContentAccess.Scheduled(Instant.fromEpochMilliseconds(opening))
                    chapter.hasClass("ch-locked") -> SChapter.ContentAccess.Locked
                    else -> SChapter.ContentAccess.Open
                },
                note = chapter.selectFirst(".ch-coin-price")?.let { "${it.text()} coin" },
                stats = SChapter.Stats(views = chapter.selectFirst(".ch-views")?.count()),
            )
        }
    }

    // "YENİ" for the latest ones, then "3 gün önce", "2 hafta önce", "6 ay önce"
    private fun parseRelativeDate(date: String?): Long {
        val now = ZonedDateTime.now()
        val (count, unit) = date?.split(' ')?.takeIf { it.size > 1 } ?: return if (date == "YENİ") now.toInstant().toEpochMilli() else 0
        val age = count.toLongOrNull() ?: return 0
        return when (unit) {
            "dakika" -> now.minusMinutes(age)
            "saat" -> now.minusHours(age)
            "gün" -> now.truncatedTo(ChronoUnit.DAYS).minusDays(age)
            "hafta" -> now.truncatedTo(ChronoUnit.DAYS).minusWeeks(age)
            "ay" -> now.truncatedTo(ChronoUnit.DAYS).minusMonths(age)
            "yıl" -> now.truncatedTo(ChronoUnit.DAYS).minusYears(age)
            else -> return 0
        }.toInstant().toEpochMilli()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val request = imagesRequest(chapterUrl, client.call(chapterRequest(chapterUrl))) ?: return emptyList()
        return client.call(request).parseAs<AjaxDto<ImagesDto>>().data.pageUrls.mapIndexed { index, url -> Page(index, chapter.url, url) }
    }

    override fun getImageRequest(page: Page): Request {
        val chapterUrl = getChapterUrl(SChapter(page.url, name = ""))
        return super.getImageRequest(page).newBuilder()
            .fetch(Fetch.XHR.from(chapterUrl))
            .tag(ReaderPage::class.java, ReaderPage(chapterUrl))
            .build()
    }

    /** Tells the interceptor which chapter a page belongs to. */
    private class ReaderPage(val chapterUrl: String)

    private fun chapterRequest(chapterUrl: String) = Request.Builder().url(chapterUrl).headers(headers).fetch(Fetch.DOCUMENT).build()

    // Null for a chapter to unlock
    private fun imagesRequest(chapterUrl: String, page: Response): Request? {
        val html = page.body.string()
        if ("-private-overlay\"" in html) throw IOException("Bu bölümü okumak için WebView üzerinden giriş yapın")
        val (site, data) = READER.find(html)?.destructured ?: return null
        val reader = data.parseAs<ReaderDto>()
        val form = FormBody.Builder()
            .add("action", "${site}_get_chapter_images")
            .add("nonce", AJAX_VARS.find(html)!!.groupValues[1].parseAs<AjaxVarsDto>().nonce)
            .add("chapter_id", reader.chapterId.toString())
            .add("load_time", reader.loadTime.toString())
            .add("page_token", reader.pageToken)
            .add("enc", "1")
            .build()
        return Request.Builder().url(ajaxUrl).headers(headers).post(form).fetch(Fetch.XHR.from(chapterUrl)).build()
    }

    // The app keeps the page list of a chapter for longer than its links work
    protected fun pageInterceptor(chain: Interceptor.Chain): Response {
        var request = chain.request()
        val file = request.url.queryParameter("p") ?: return chain.proceed(request)
        var response = chain.proceed(request)
        if (response.code == 410) {
            response.close()
            val pageUrl = chain.renewedPageUrls(request.tag(ReaderPage::class.java)!!.chapterUrl).first { it.queryParameter("p") == file }
            request = request.newBuilder().url(pageUrl).build()
            response = chain.proceed(request)
        }
        if (!response.isSuccessful || request.url.queryParameter("e") != "1") return response
        val chapterKey = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(request.url.fragment!!)
        return response.aesDecrypt(aesCtr(file.hmacSha256(chapterKey), ByteArray(16)))
    }

    // Last renewed chapter, so its other pages need no further request
    private var renewed: RenewedChapter? = null

    // Links work for half an hour; renewed ones are reused for 10 minutes of it
    @Synchronized
    private fun Interceptor.Chain.renewedPageUrls(chapterUrl: String): List<HttpUrl> {
        renewed?.takeIf { it.chapterUrl == chapterUrl && it.fetched.elapsedNow() < 10.minutes }?.let { return it.pageUrls }
        val request = imagesRequest(chapterUrl, load(chapterRequest(chapterUrl))) ?: throw HttpException(403)
        val pageUrls = load(request).parseAs<AjaxDto<ImagesDto>>().data.pageUrls.map { it.toHttpUrl() }
        renewed = RenewedChapter(chapterUrl, TimeSource.Monotonic.markNow(), pageUrls)
        return pageUrls
    }

    private class RenewedChapter(val chapterUrl: String, val fetched: TimeMark, val pageUrls: List<HttpUrl>)

    private fun Interceptor.Chain.load(request: Request): Response {
        val response = proceed(request)
        if (response.isSuccessful) return response
        response.close()
        throw HttpException(response.code)
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/manga/", Fetch.DOCUMENT).asJsoup()
        .select("#genre-filters .filter-item:not([data-slug=all])")
        .map { GenreDto(it.text(), it.attr("data-slug")) }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = getFilters(data?.parseAs<List<GenreDto>>())

    companion object {
        private val TURKISH = Locale.forLanguageTag("tr")
        private val ISTANBUL = ZoneId.of("Europe/Istanbul")
        private val OPENING_DATE = DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", TURKISH)
        private val READER = Regex("""window\.(\w+)ChapterData\s*=\s*(\{.+?\});""")
        private val AJAX_VARS = Regex("""var \w+_ajax_vars\s*=\s*(\{.+?\});""")
    }
}
