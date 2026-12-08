package eu.kanade.tachiyomi.extension.zh.ikmmh

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

@Source
abstract class Ikmmh : KeiSource() {

    override fun Headers.Builder.configureHeaders(): Headers.Builder = apply {
        // Non-Android/iOS user agents get a not-found page
        set("User-Agent", get("User-Agent")!!.toMobileUserAgent())
    }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = this
        .rateLimit(permits = 2, period = 500.milliseconds) { it.host == baseUrl.toHttpUrl().host }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val document = client.get("$baseUrl/update/$page.html", Fetch.DOCUMENT).asJsoup()
        return MangasPage(document.toMangas(), page < LATEST_MAX_PAGES)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val url = "$baseUrl/search".toHttpUrl().newBuilder()
                .addQueryParameter("searchkey", query)
                .build()
            val document = client.get(url, Fetch.DOCUMENT).asJsoup()
            return MangasPage(document.toMangas(), hasNextPage = false)
        }

        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("booklists")
            .addPathSegment(filters.firstInstanceOrNull<AreaFilter>()?.selected() ?: "9")
            .addPathSegment(filters.firstInstanceOrNull<TagFilter>()?.selected() ?: "全部")
            .addPathSegment(filters.firstInstanceOrNull<StatusFilter>()?.selected() ?: "3")
            .addPathSegment("$page.html")
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.toMangas()
        return MangasPage(mangas, mangas.size == PAGE_SIZE)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            if (fetchDetails) {
                client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup().parseDetails(manga.url)
            } else {
                manga
            }
        },
        chapters = { if (fetchChapters) fetchChapterList(manga) else chapters },
    )

    private fun Document.parseDetails(url: String): SManga {
        // Authors are joined with an escaped comma: "Son Yua\,RAKO"
        val authors = meta("og:novel:author")?.replace("\\,", ",")
        return SManga(
            url = url,
            title = meta("og:title")!!,
            thumbnailUrl = meta("og:image"),
            author = authors,
            artist = authors,
            status = when (meta("og:novel:status")) {
                "完结" -> SManga.Status.COMPLETED
                "连载" -> SManga.Status.ONGOING
                else -> SManga.Status.UNKNOWN
            },
            description = MarkdownDescription.Builder()
                .description(selectFirst("#js_desc_content"))
                .build(),
            genre = meta("og:novel:category")?.split(',')?.filter { it.isNotEmpty() }?.joinToString(),
        )
    }

    private fun Document.meta(property: String): String? = selectFirst("meta[property=$property]")?.attr("content")

    private suspend fun fetchChapterList(manga: SManga): List<SChapter> {
        val url = "$baseUrl/api/comic/zyz/chapters".toHttpUrl().newBuilder()
            .addQueryParameter("ph", "1")
            .addQueryParameter("tempid", "3")
            .addQueryParameter("zpid", getMangaUrl(manga).toHttpUrl().pathSegments[1])
            .addQueryParameter("page", "0")
            .addQueryParameter("line", "48")
            .addQueryParameter("orderby", "desc")
            .build()
        // The API escapes commas in names as "\,", which isn't valid JSON
        return client.get(url, Fetch.XHR).parseAs<ChapterListDto> { it.replace("\\,", ",") }.length.map {
            SChapter(
                url = it.url,
                name = it.name,
                chapterNumber = it.num,
                dateUpload = DATE_FORMAT.tryParseDate(it.stime, SITE_ZONE),
            )
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "book") return null
        val bookUrl = "/book/${url.pathSegments.getOrNull(1) ?: return null}/"

        return client.get(baseUrl + bookUrl, Fetch.DOCUMENT).asJsoup().parseDetails(bookUrl).apply { initialized = true }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        // /chapter/{aid}/{cid}.html
        val (aid, file) = chapterUrl.toHttpUrl().pathSegments.drop(1)
        val cid = file.substringBefore('.')
        val ctok = client.get(chapterUrl, Fetch.DOCUMENT).use { it.header("x-mk-ctok") }
            ?: throw Exception("未获取到章节令牌，请重试")

        val pages = mutableListOf<Page>()
        do {
            val body = FormBody.Builder()
                .add("id", cid)
                .add("aid", aid)
                .add("offset", pages.size.toString())
                .add("limit", "10")
                .add("ctok", ctok)
                .build()
            val data = client.post("$baseUrl/api/comic/read/pics", Fetch.XHR.from(chapterUrl), body).parseAs<PicsDto>().data
            data.pic.mapTo(pages) { Page(index = pages.size, imageUrl = it.pic) }
        } while (data.pic.isNotEmpty() && pages.size < data.total)
        return pages
    }

    override fun getFilterList(data: JsonElement?) = buildFilterList()

    private companion object {
        // One page per day of the past week
        const val LATEST_MAX_PAGES = 7
        const val PAGE_SIZE = 48
        val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.ROOT)
        val SITE_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
    }
}

private fun Document.toMangas(): List<SManga> = select("li.item.comic-item").map { item ->
    SManga(
        url = item.selectFirst("a")!!.attr("href"),
        title = item.selectFirst("p.title")!!.text(),
        thumbnailUrl = item.selectFirst("img.img")?.absUrl("src"),
    )
}

// The app's user agent on Chrome's reduced Android platform, unless it already names Android or iPhone
private fun String.toMobileUserAgent() = if ("Android" in this || "iPhone" in this) this else replaceFirst(PLATFORM_REGEX, "(Linux; Android 10; K)")

private val PLATFORM_REGEX = Regex("""\([^)]*\)""")
