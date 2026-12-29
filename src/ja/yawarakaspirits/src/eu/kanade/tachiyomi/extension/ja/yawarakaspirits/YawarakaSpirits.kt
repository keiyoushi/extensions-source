package eu.kanade.tachiyomi.extension.ja.yawarakaspirits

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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstance
import keiyoushi.utils.tryParseDate
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class YawarakaSpirits : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", getFilterList(null))

    override suspend fun getLatestMangaList(page: Int): MangasPage = MangasPage(getMangaList("", "article.newrelease"), false)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val paths = filters.firstInstance<ListFilter>().paths
        if (query.isBlank()) return MangasPage(getMangaList(paths[page - 1]), page < paths.size)

        // The site has no search
        val mangas = coroutineScope { paths.map { async { getMangaList(it) } }.awaitAll() }.flatten()
        return MangasPage(mangas.filter { it.title.contains(query.trim(), ignoreCase = true) }, false)
    }

    private suspend fun getMangaList(path: String, section: String = "article"): List<SManga> = client.get("$baseUrl/$path", Fetch.DOCUMENT).asJsoup()
        .select("$section li a:has(img):has(strong)").map { link ->
            SManga(
                url = link.absUrl("href").toHttpUrl().encodedPath,
                title = link.selectFirst("strong")!!.text(),
                thumbnailUrl = link.selectFirst("img")!!.absUrl("src"),
            )
        }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        // The second part of a one-shot is in index2.html
        val file = url.pathSegments.getOrNull(1)?.takeIf { it.startsWith("index") } ?: "index.html"
        val mangaUrl = "/${url.pathSegments[0]}/$file"
        val document = client.get("$baseUrl$mangaUrl", Fetch.DOCUMENT).asJsoup()
        // The lists and the news have the same form of address
        if (document.selectFirst("header.header h2") == null) return null
        return parseUpdate(SManga(url = mangaUrl, title = ""), document, fetchDetails = true).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = parseUpdate(manga, client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup(), fetchDetails)

    private fun parseUpdate(manga: SManga, document: Document, fetchDetails: Boolean) = SMangaUpdate(
        manga = { if (fetchDetails) parseDetails(manga.url, document) else manga },
        chapters = { parseChapters(manga.url, document) },
    )

    private suspend fun parseDetails(url: String, document: Document): SManga {
        val header = document.selectFirst("header.header")!!
        val credits = header.selectFirst("p strong")?.text()
        val people = CREDIT.findAll(credits.orEmpty()).associate { it.groupValues[1] to it.groupValues[2] }
        val banner = header.selectFirst("img")
        // The pages of one-shots have no cover and no description, but their list does
        val list = if (banner == null) ListFilter.ONE_SHOTS else ListFilter.ONGOING
        val card = client.get("$baseUrl/$list", Fetch.DOCUMENT).asJsoup().selectFirst("article a[href=$url]")
        // Other series' books are shown too
        val book = document.selectFirst("div.pickup__image img[src*=/${url.split('/')[1]}_]")
        return SManga(
            url = url,
            title = header.selectFirst("h2")!!.text(),
            author = people["原作"] ?: people["原案"] ?: credits,
            // Without a role, the first name is the artist's
            artist = people["漫画"] ?: people["作画"] ?: credits?.substringBefore('／')?.takeIf { people.isNotEmpty() },
            description = MarkdownDescription.Builder()
                .description((document.selectFirst("section.page__message p") ?: card?.selectFirst("dd"))?.apply { select("rp, rt").remove() })
                .build(),
            status = when {
                banner == null || card == null || document.selectFirst("section.page__read dt:contains(最終話)") != null -> SManga.Status.COMPLETED
                else -> SManga.Status.ONGOING
            },
            thumbnailUrl = (book ?: banner ?: card?.selectFirst("img"))?.absUrl("src"),
            banner = banner?.absUrl("src"),
            externalLinks = document.select("section.page__read a[href^=http]").map { SManga.ExternalLink(it.selectFirst("dt")!!.text(), it.attr("href")) },
            extraInfo = listOf(SManga.ExtraInfo("お知らせ", document.selectFirst("section.page__info dd:contains(次回更新日)")?.text())),
        )
    }

    private fun parseChapters(url: String, document: Document): List<SChapter> {
        val dates = document.select("section.page__info a:has(dt)").associate { it.absUrl("href") to it.selectFirst("dt")!!.text() }
        return document.select("section.page__read a[href~=\\d_\\d+\\.html|^index]").map { link ->
            val name = link.select("dt, dd").eachText().joinToString(" ")
            val file = link.attr("href").substringAfterLast('/')
            SChapter(
                url = link.absUrl("href").toHttpUrl().encodedPath,
                name = name,
                number = when {
                    file.startsWith("sp") -> null
                    NUMBER_IN_ADDRESS.containsMatchIn(name) -> file.substringBefore('_').toDouble()
                    else -> Double.NaN
                },
                dateUpload = parseDate(dates[link.absUrl("href")]),
                thumbnail = SChapter.Thumbnail(link.selectFirst("img")!!.absUrl("src"), 400.0 / 240),
            )
        }.ifEmpty { listOfNotNull(parseOneShot(url, document)) }
    }

    // Most one-shots open on their pages, without a list of chapters
    private fun parseOneShot(url: String, document: Document): SChapter? {
        document.selectFirst(PAGES) ?: return null
        val header = document.selectFirst("header.header")!!
        return SChapter(
            url = url,
            name = header.selectFirst("h3")?.text() ?: "読み切り",
            dateUpload = parseDate(header.selectFirst("span.-date")?.text()?.substringAfter(": ")),
        )
    }

    private fun parseDate(date: String?) = dateFormat.tryParseDate(date, JAPAN)

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select(PAGES).mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("src")) }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(ListFilter())

    companion object {
        // Some chapters end with a banner of the site, from another host
        private const val PAGES = "div.page__detail__vertical img[src*=//cdn.]"

        // 原作 沖田円（文庫刊）／キャラクター原案 條／漫画 拓平
        private val CREDIT = Regex("""(?:^|[\s\u3000／/])(原作|原案|漫画|作画)(?:・\S+?)?[\s\u3000：:／/]+(.+?)(?=[\s\u3000]*(?:[（(［\[©／/]|$|[\s\u3000](?:原作|漫画|作画|監修|キャラクター)))""")

        // Kanji numerals, last chapters and dates: the app can't read the number off the name, but the address has it
        private val NUMBER_IN_ADDRESS = Regex("""^(?:第[一二三四五六七八九十百]|最終|\d{4}年)""")
        private val JAPAN = ZoneId.of("Asia/Tokyo")
        private val dateFormat = DateTimeFormatter.ofPattern("yyyy/M/d", Locale.ROOT)
    }
}
