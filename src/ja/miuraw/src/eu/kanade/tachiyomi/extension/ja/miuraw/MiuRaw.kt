package eu.kanade.tachiyomi.extension.ja.miuraw

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import java.util.Calendar

@Source
abstract class MiuRaw : KeiSource() {
    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(page, "views")

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(page, "date")

    private suspend fun getMangaList(page: Int, orderBy: String): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("manga")
            if (page > 1) {
                addPathSegment("page")
                addPathSegment(page.toString())
            }
            addPathSegment("")
            addQueryParameter("orderby", orderBy)
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return parseMangasPage(document)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            if (page > 1) {
                addPathSegment("page")
                addPathSegment(page.toString())
                addPathSegment("")
            }
            addQueryParameter("s", query)
            addQueryParameter("post_type", "manga")
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return parseMangasPage(document)
    }

    private fun parseMangasPage(document: Document): MangasPage {
        val mangas = document.select(".manga-card").map { element ->
            SManga(
                url = getUrlWithoutDomain(element.selectFirst("a.manga-card-thumb")!!.absUrl("href")),
                title = element.selectFirst(".manga-card-title")!!.text().replace(TITLE_SUFFIX, ""),
                thumbnailUrl = element.selectFirst(".manga-card-thumb img")?.absUrl("src"),
            )
        }

        val hasNextPage = mangas.size >= 40 && document.selectFirst(".pagination a:has(i.fa-chevron-right)") != null
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "manga") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() && it != "page" } ?: return null

        val manga = SManga(url = "/manga/$slug/", title = "")
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
            .apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseDetails(manga, document), parseChapters(document))
    }

    private fun parseDetails(manga: SManga, document: Document) = SManga(
        url = manga.url,
        title = document.selectFirst(".md-title")!!.text().replace(TITLE_SUFFIX, ""),
        author = document.select(".md-meta-row:has(.fa-user) .md-meta-val").text().takeIf { it != "更新中" },
        status = parseStatus(document.selectFirst(".md-meta-row:has(.fa-rss) .md-meta-val")?.text()),
        genres = document.select(".md-tag").map { it.text() },
        description = MarkdownDescription.Builder()
            .description(document.selectFirst(".md-desc-content"))
            .build(),
        thumbnailUrl = document.selectFirst(".md-cover img")?.absUrl("src"),
    )

    private fun parseStatus(status: String?) = when {
        status == null -> SManga.Status.UNKNOWN
        status.contains("連載中") -> SManga.Status.ONGOING
        status.contains("完結") -> SManga.Status.COMPLETED
        else -> SManga.Status.UNKNOWN
    }

    private fun parseChapters(document: Document): List<SChapter> = document.select(".md-chapter-row").map { element ->
        val link = element.selectFirst(".md-chapter-name a")!!
        SChapter(
            url = getUrlWithoutDomain(link.absUrl("href")),
            name = link.ownText(),
            dateUpload = parseRelativeDate(element.selectFirst(".md-chapter-time")?.text()),
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (chapter.url.startsWith("http")) {
            throw Exception("この章のURLは古くなっています。マンガを更新してください。")
        }

        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()

        return document.select(".reader-page img")
            .map { it.absUrl("src") }
            .filterNot(::isOldSiteImage)
            .mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    private fun isOldSiteImage(url: String): Boolean {
        val host = url.toHttpUrl().host
        return host in OLD_SITE_HOSTS || host == baseUrl.toHttpUrl().host
    }

    private fun parseRelativeDate(date: String?): Long {
        if (date == null) return 0L

        val calendar = Calendar.getInstance()
        val amount = date.takeWhile { it in '0'..'9' }.toIntOrNull() ?: return 0L

        when {
            date.contains("秒前") -> calendar.add(Calendar.SECOND, -amount)
            date.contains("分前") -> calendar.add(Calendar.MINUTE, -amount)
            date.contains("時間前") -> calendar.add(Calendar.HOUR, -amount)
            date.contains("日前") -> calendar.add(Calendar.DATE, -amount)
            date.contains("週間前") -> calendar.add(Calendar.WEEK_OF_YEAR, -amount)
            date.contains("ヶ月前") -> calendar.add(Calendar.MONTH, -amount)
            date.contains("年前") -> calendar.add(Calendar.YEAR, -amount)
            else -> return 0L
        }

        return calendar.timeInMillis
    }

    companion object {
        // Lists write the suffix with an en dash, some series pages with a hyphen
        private val TITLE_SUFFIX = Regex("""\s*\(Raw [-\u2013] Free\)$""")

        // Banners and dead links from the site's old domains and its old image proxy, left in chapter page lists
        private val OLD_SITE_HOSTS = setOf("rawnaver.com", "rawzo.net", "rawxz.cfd")
    }
}
