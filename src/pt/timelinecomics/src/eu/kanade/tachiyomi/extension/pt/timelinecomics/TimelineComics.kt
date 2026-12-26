package eu.kanade.tachiyomi.extension.pt.timelinecomics

import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import kotlin.time.Duration

@Source
abstract class TimelineComics : KeiSource() {

    // No time limit for the whole call since some files are over 100 MB (the read timeout still stops a stalled download)
    private val pdfClient by lazy { client.newBuilder().callTimeout(Duration.ZERO).build() }

    private val pdfReader = PdfReader("timelinecomics_pdf", download = ::downloadPdf)

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(pdfReader)

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select(".PopularPosts li").map { post ->
            val link = post.selectFirst(".item-title a")!!
            SManga(
                url = getUrlWithoutDomain(link.absUrl("href")),
                title = link.text(),
                thumbnailUrl = post.selectFirst(".item-thumbnail img")?.absUrl("src")?.let(::coverUrl),
            )
        }
        return MangasPage(mangas, false)
    }

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", FilterList())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val label = filters.firstInstanceOrNull<LabelFilter>()?.state.orEmpty().trim()
        val search = if (label.isEmpty()) query.trim() else "${query.trim()} label:\"$label\"".trim()
        val url = "$baseUrl/feeds/posts/summary".toHttpUrl().newBuilder()
            .addQueryParameter("alt", "json")
            .apply { if (search.isNotEmpty()) addQueryParameter("q", search) }
            .addQueryParameter("start-index", ((page - 1) * PAGE_SIZE + 1).toString())
            .addQueryParameter("max-results", PAGE_SIZE.toString())
            .build()
        val posts = client.get(url, Fetch.XHR).parseAs<FeedResponseDto>().feed.entry
        return MangasPage(posts.map { it.toSManga() }, posts.size == PAGE_SIZE)
    }

    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        if (url.host != baseUrl.toHttpUrl().host || !url.encodedPath.startsWith("/search/label/")) {
            return super.getMangasByUrl(url, page)
        }
        val label = LabelFilter().apply { state = url.pathSegments[2] }
        return getSearchMangaList(page, "", FilterList(label))
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val isPost = url.pathSegments.size == 3 && url.encodedPath.endsWith(".html")
        if (url.host != baseUrl.toHttpUrl().host || !isPost) return null
        return getMangaUpdate(SManga(url = url.encodedPath, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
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

    private fun Document.toSManga(url: String): SManga {
        val labels = select(".post-labels a").map { it.text() }
        return SManga(
            url = url,
            title = selectFirst(".post-title")!!.text(),
            thumbnailUrl = selectFirst("meta[property=og:image]")?.attr("content")?.let(::coverUrl),
            contentRating = SManga.ContentRating.Adults.takeIf { "18+" in labels },
            genres = labels,
            status = if ("Completos" in labels) SManga.Status.COMPLETED else SManga.Status.UNKNOWN,
        )
    }

    // One chapter per Drive file, as several links can lead to the same file, the post's last file first
    private fun Document.toSChapters() = select(".post-body a[href]")
        .mapNotNull { link -> link.driveFile()?.let { it to link } }
        .groupBy({ it.first }, { it.second })
        .mapNotNull { (file, links) ->
            val name = links.firstNotNullOfOrNull { it.chapterName() } ?: return@mapNotNull null
            SChapter(url = file, name = name)
        }
        .reversed()

    // Links are drive.google.com/open?id=<id> or drive.google.com/file/d/<id>/view, with a resource key for some
    private fun Element.driveFile(): String? {
        val url = absUrl("href").toHttpUrlOrNull()?.takeIf { it.host == "drive.google.com" } ?: return null
        val id = url.queryParameter("id")
            ?: url.pathSegments.getOrNull(2)?.takeIf { url.pathSegments[1] == "d" }
            ?: return null
        val resourceKey = url.queryParameter("resourcekey")?.let { "&resourcekey=$it" }.orEmpty()
        return "/open?id=$id$resourceKey"
    }

    // The caption under a cover can hold more than its link, like "Green Lantern" above a link "024"
    private fun Element.chapterName(): String? {
        val cell = closest("td")?.takeIf { td -> td.select("a[href]").mapNotNull { it.driveFile() }.distinct().size == 1 }
        return (cell ?: this).textOrNull()
    }

    override fun getChapterUrl(chapter: SChapter) = "https://drive.google.com${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val fileUrl = getChapterUrl(chapter).toHttpUrl().newBuilder()
            .host(DOWNLOAD_HOST)
            .encodedPath("/download")
            .addQueryParameter("export", "download")
            .build()
        return pdfReader.getPageList(fileUrl)
    }

    override suspend fun getImageUrl(page: Page): String = pdfReader.getImageUrl(page)

    override fun getFilterList(data: JsonElement?) = FilterList(
        Filter.Header("Nome de um marcador do blog, como Batman ou 18+"),
        LabelFilter(),
    )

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
        const val PAGE_SIZE = 20
        const val DOWNLOAD_HOST = "drive.usercontent.google.com"
        const val SIGN_IN_HOST = "accounts.google.com"
        val NO_STORE = CacheControl.Builder().noStore().build()
    }
}
