package eu.kanade.tachiyomi.extension.zh.dongmanmanhua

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
import keiyoushi.utils.tryParseDate
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class DongmanManhua : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().addPathSegment("dailySchedule").build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()

        val entries = document.select("div#dailyList .daily_section li a, div.daily_lst.comp li a")
            .map(::mangaFromElement)
            .distinctBy { it.url }

        return MangasPage(entries, false)
    }

    private fun mangaFromElement(element: Element) = SManga(
        url = getUrlWithoutDomain(element.absUrl("href")),
        title = element.selectFirst("p.subj")!!.text(),
        thumbnailUrl = element.selectFirst("img")?.absUrl("src"),
    )

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("dailySchedule")
            .addQueryParameter("sortOrder", "UPDATE")
            .addQueryParameter("webtoonCompleteType", "ONGOING")
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val day = LocalDate.now(SITE_ZONE).dayOfWeek.name

        val entries = document.select("div#dailyList > div._list_$day li > a")
            .map(::mangaFromElement)
            .distinctBy { it.url }

        return MangasPage(entries, false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("search")
            addQueryParameter("keyword", query)
            if (page > 1) {
                addQueryParameter("page", page.toString())
            }
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val entries = document.select("#content > div.card_wrap.search ul:not(#filterLayer) li a")
            .map(::mangaFromElement)
        val hasNextPage = document.selectFirst("div.more_area, div.paginate a[onclick] + a") != null

        return MangasPage(entries, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.lastOrNull() != "list") return null
        val titleNo = url.queryParameter("title_no") ?: return null

        val listUrl = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments(url.encodedPath.removePrefix("/"))
            .addQueryParameter("title_no", titleNo)
            .build()
        val document = client.get(listUrl, Fetch.DOCUMENT).asJsoup()
        return mangaDetailsParse(document, getUrlWithoutDomain(listUrl.toString())).apply {
            initialized = true
        }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        val updatedManga = mangaDetailsParse(document, manga.url)

        if (!fetchChapters) return SMangaUpdate(updatedManga, chapters)

        return SMangaUpdate(updatedManga, chapterListParse(document))
    }

    private fun mangaDetailsParse(document: Document, url: String): SManga {
        val detailElement = document.selectFirst(".detail_header .info")
        val infoElement = document.selectFirst("#_asideDetail")

        return SManga(url = url, title = document.selectFirst("h1.subj, h3.subj")!!.text()).apply {
            author = detailElement?.selectFirst(".author:nth-of-type(1)")?.ownText()
                ?: detailElement?.selectFirst(".author_area")?.ownText()
            artist = detailElement?.selectFirst(".author:nth-of-type(2)")?.ownText()
                ?: detailElement?.selectFirst(".author_area")?.ownText() ?: author
            // One element per series, genres separated by spaces
            genres = detailElement?.select(".genre").orEmpty().flatMap { it.text().split(' ') }.filter(String::isNotEmpty)
            description = MarkdownDescription.Builder()
                .description(infoElement?.selectFirst("p.summary"))
                .build()
            status = with(infoElement?.selectFirst("p.day_info")?.text().orEmpty()) {
                when {
                    contains("更新") -> SManga.Status.ONGOING
                    contains("完结") -> SManga.Status.COMPLETED
                    else -> SManga.Status.UNKNOWN
                }
            }
            thumbnailUrl = document.selectFirst("#content > div.cont_box > div.detail_body")?.attr("style")
                ?.let { backgroundUrlRegex.find(it)?.groupValues?.get(1) }
                ?.let { baseUrl.toHttpUrl().resolve(it)?.toString() }
                ?: document.selectFirst("#content > div.cont_box > div.detail_header > span.thmb img:not([alt='Representative image'])")
                    ?.absUrl("src")
        }
    }

    private suspend fun chapterListParse(firstPage: Document): List<SChapter> {
        var document = firstPage
        val chapters = mutableListOf<SChapter>()

        while (true) {
            document.select("ul#_listUl li").mapTo(chapters, ::chapterFromElement)
            val next = document.selectFirst("div.paginate a[onclick] + a") ?: break
            document = client.get(next.absUrl("href"), Fetch.DOCUMENT).asJsoup()
        }
        return chapters
    }

    private fun chapterFromElement(element: Element) = SChapter(
        url = getUrlWithoutDomain(element.selectFirst("a")!!.absUrl("href")),
        name = element.selectFirst("span.subj span")!!.text(),
        dateUpload = dateFormat.tryParseDate(element.selectFirst("span.date")?.text(), SITE_ZONE),
        hasMusic = element.selectFirst("em.ico_bgm") != null,
    )

    private val dateFormat = DateTimeFormatter.ofPattern("yyyy-M-d", Locale.ROOT)

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()

        // One track per episode, played from the top
        val music = document.selectFirst("div#naverAudioPlayer script:containsData(prismplayer)")?.data()
            ?.let { bgmRegex.find(it)?.groupValues?.get(1) }
            ?.let { baseUrl.toHttpUrl().resolve(it)?.toString() }

        return document.select("div#_imageList > img").mapIndexed { i, element ->
            Page(i, imageUrl = element.attr("data-url"), musicKey = music)
        }
    }

    // The player's `source:` mp3 url
    private val bgmRegex = Regex("""\bsource\s*:\s*["']([^"']+)["']""")

    // The background-image url of an inline style
    private val backgroundUrlRegex = Regex("""url\(['"]?([^'")]+)""")
}

private val SITE_ZONE = ZoneId.of("Asia/Shanghai")
