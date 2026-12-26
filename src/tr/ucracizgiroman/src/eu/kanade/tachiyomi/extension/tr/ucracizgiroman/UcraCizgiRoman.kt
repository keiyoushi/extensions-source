package eu.kanade.tachiyomi.extension.tr.ucracizgiroman

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.pdf.PdfReader
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDate
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.ChronoField
import java.util.Locale
import kotlin.time.Duration

@Source
abstract class UcraCizgiRoman : KeiSource() {
    // No time limit for the whole call since some files are large (the read timeout still stops a stalled download)
    private val pdfClient by lazy { client.newBuilder().callTimeout(Duration.ZERO).build() }

    private val pdfReader = PdfReader("ucracizgiroman_pdf", download = ::downloadPdf)

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(pdfReader)

    override suspend fun getPopularMangaList(page: Int) = getSeries(page, "", "published")

    override suspend fun getLatestMangaList(page: Int) = getSeries(page, "", "updated")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getSeries(page, query.trim(), "published")

    // Series posts are the ones with a status line, like "DURUM: Tamamlandı"
    private suspend fun getSeries(page: Int, query: String, order: String): MangasPage {
        val url = "$baseUrl/feeds/posts/summary".toHttpUrl().newBuilder()
            .addQueryParameter("alt", "json")
            .addQueryParameter("q", "DURUM $query".trim())
            .addQueryParameter("orderby", order)
            .addQueryParameter("start-index", ((page - 1) * PAGE_SIZE + 1).toString())
            // One more than a page tells whether another one follows: the search feed has no total
            .addQueryParameter("max-results", (PAGE_SIZE + 1).toString())
            .build()
        val posts = client.get(url, Fetch.XHR).parseAs<FeedResponseDto>().feed.entry
        return MangasPage(posts.take(PAGE_SIZE).map { it.toSManga() }, posts.size > PAGE_SIZE)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        // The blog's Blogger address, used by its older links, redirects to the site
        val isSite = url.host == baseUrl.toHttpUrl().host || url.host == BLOGSPOT_HOST
        val isPost = url.pathSegments.size == 3 && url.encodedPath.endsWith(".html")
        if (!isSite || !isPost) return null
        val document = client.get(postPage(url.encodedPath), Fetch.DOCUMENT).asJsoup()
        // An issue's download button leads to its series' post, which lists all the issues
        val seriesUrl = document.select("div.post_body a[href]")
            .firstOrNull { it.text().equals("Sayıyı İndir", ignoreCase = true) }
            ?.absUrl("href")?.toHttpUrlOrNull()
            ?.takeIf { it.host == baseUrl.toHttpUrl().host || it.host == BLOGSPOT_HOST }
            ?.encodedPath
        val (path, post) = when {
            seriesUrl != null -> seriesUrl to client.get(postPage(seriesUrl), Fetch.DOCUMENT).asJsoup()
            document.selectFirst("div.issue") != null || document.isReadable() -> url.encodedPath to document
            // Other posts, like the site's lists of series
            else -> return null
        }
        return post.toSManga(path).apply { initialized = true }
    }

    private fun postPage(path: String) = baseUrl.toHttpUrl().newBuilder().encodedPath(path).build()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(document.toSManga(manga.url), document.toSChapters(manga.url))
    }

    private fun Document.toSManga(url: String): SManga {
        // Lines like "YAYINEVİ: Marvel", then the summary
        val lines = selectFirst("p#description")?.html()?.split(LINE_BREAK_REGEX)
            ?.map { Jsoup.parseBodyFragment(it).text() }
            .orEmpty()
        val fields = lines.mapNotNull { FIELD_REGEX.matchEntire(it)?.destructured }.associate { (name, value) -> name to value }
        val status = when (fields["DURUM"]?.lowercase(TURKISH)) {
            "devam ediyor" -> SManga.Status.ONGOING
            "tamamlandı" -> SManga.Status.COMPLETED
            "teliflendi" -> SManga.Status.LICENSED
            else -> SManga.Status.UNKNOWN
        }
        val isFinished = status == SManga.Status.COMPLETED || selectFirst("div.issue") == null
        return SManga(
            url = url,
            title = selectFirst("h1.post_title")!!.text(),
            altTitles = listOfNotNull(fields["ORİJİNAL İSİM"]),
            thumbnailUrl = selectFirst("img#cover")?.absUrl("src")?.let(::coverUrl),
            status = status,
            description = MarkdownDescription.Builder()
                .description(lines.filterNot(FIELD_REGEX::matches).joinToString("\n").trim())
                .build(),
            extraInfo = listOf(
                SManga.ExtraInfo("Ana seri", fields["ANA SERİ"]),
                SManga.ExtraInfo("Yayınevi", fields["YAYINEVİ"]),
                SManga.ExtraInfo("Yayın yılı", fields["YAYIN YILI"]),
                SManga.ExtraInfo("Seri", fields["SERİ"]),
            ),
            updateStrategy = if (isFinished) UpdateStrategy.ONLY_FETCH_ONCE else UpdateStrategy.ALWAYS_UPDATE,
        )
    }

    // A series post lists its issues, each with a link to the post that reads it; a single issue reads in its own post
    private fun Document.toSChapters(postUrl: String): List<SChapter> {
        if (selectFirst("div.issue") == null) {
            if (!isReadable()) return emptyList()
            return listOf(
                SChapter(
                    url = postUrl,
                    name = selectFirst("h1.post_title")!!.text(),
                    dateUpload = postDate(postUrl),
                ),
            )
        }
        val issues = select("div.issue li").mapNotNull { issue ->
            val link = issue.select("a[href]").firstOrNull { it.text().equals("Online Oku", ignoreCase = true) } ?: return@mapNotNull null
            val url = getUrlWithoutDomain(link.absUrl("href"))
            SChapter(
                url = url,
                name = issue.selectFirst(".uk-accordion-title")!!.text(),
                dateUpload = postDate(url),
            )
        }.distinctBy { it.url }
        // The list is in reading order, which the titles' numbers don't always give (crossovers, years in titles)
        issues.forEachIndexed { i, chapter -> chapter.number = i + 1.0 }
        return issues.reversed()
    }

    // Post addresses only give their month: /2024/09/<slug>.html
    private fun postDate(url: String) = MONTH_FORMAT.tryParseDate(url.removePrefix("/").take(7), TURKEY)

    private fun Document.isReadable() = selectFirst(DRIVE_FRAME) != null || imagePages().isNotEmpty()

    // A few posts show their pages as images instead of a PDF, outside any link
    private fun Document.imagePages() = select("div.post_body div.separator img").filter { it.closest("a[href]") == null }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        // The post shows its PDF through Drive's viewer: drive.google.com/file/d/<id>/preview
        val frame = document.selectFirst(DRIVE_FRAME)
            ?: return document.imagePages().mapIndexed { i, image -> Page(i, imageUrl = image.absUrl("src")) }
        val fileId = frame.absUrl("src").toHttpUrl().pathSegments[2]
        val fileUrl = "https://$DOWNLOAD_HOST/download".toHttpUrl().newBuilder()
            .addQueryParameter("id", fileId)
            .addQueryParameter("export", "download")
            .build()
        return pdfReader.getPageList(fileUrl)
    }

    override suspend fun getImageUrl(page: Page): String = pdfReader.getImageUrl(page)

    private suspend fun downloadPdf(url: HttpUrl): Response {
        var response = pdfClient.get(url, Fetch.DOCUMENT, NO_STORE, ensureSuccess = false)
        // Files that aren't public lead to a sign-in page, deleted ones to a 404
        if (response.request.url.host == SIGN_IN_HOST || response.code == 404) {
            response.close()
            throw IOException("This file isn't available on Google Drive")
        }
        // Drive answers with a page for errors, like an exceeded download quota, and for files too big to scan for
        // viruses (over 100 MB), whose form downloads them anyway when it is sent from that page
        if (response.isHtml()) {
            val page = response.asJsoup()
            val form = page.selectFirst("form#download-form") ?: throw IOException(page.driveError())
            val formUrl = form.absUrl("action").toHttpUrl().newBuilder().apply {
                form.select("input[type=hidden]").forEach { addQueryParameter(it.attr("name"), it.attr("value")) }
            }.build()
            response = pdfClient.get(formUrl, Fetch.DOCUMENT.from(page.location()), NO_STORE, ensureSuccess = false)
            if (response.isHtml()) throw IOException(response.asJsoup().driveError())
        }
        return response
    }

    private fun Response.isHtml() = body.contentType()?.subtype == "html"

    private fun Document.driveError() = selectFirst(".uc-error-subcaption")?.text() ?: title()

    private companion object {
        const val PAGE_SIZE = 24
        const val BLOGSPOT_HOST = "ucracizgiroman.blogspot.com"
        const val DRIVE_FRAME = "iframe[src*=drive.google.com/file/d/]"
        const val DOWNLOAD_HOST = "drive.usercontent.google.com"
        const val SIGN_IN_HOST = "accounts.google.com"
        val NO_STORE = CacheControl.Builder().noStore().build()
        val TURKISH: Locale = Locale.forLanguageTag("tr")
        val TURKEY: ZoneId = ZoneId.of("Europe/Istanbul")
        val MONTH_FORMAT: DateTimeFormatter = DateTimeFormatterBuilder()
            .appendPattern("yyyy/MM")
            .parseDefaulting(ChronoField.DAY_OF_MONTH, 1)
            .toFormatter()
        val LINE_BREAK_REGEX = Regex("""<br\s*/?>""")
        val FIELD_REGEX = Regex("""([A-ZÇĞİÖŞÜ ]+):\s*(.+)""")
    }
}
