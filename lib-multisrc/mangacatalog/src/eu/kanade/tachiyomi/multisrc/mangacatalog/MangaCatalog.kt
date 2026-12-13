package eu.kanade.tachiyomi.multisrc.mangacatalog

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.textOrNull
import keiyoushi.utils.tryParse
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.time.Instant

// Based On the original manga maniac source
// MangaCatalog is a network of sites for single franshise sites

abstract class MangaCatalog : KeiSource() {

    open val sourceList = listOf(
        name to baseUrl,
    ).sortedBy { it.first }.distinctBy { it.second }

    override val supportsLatest = false

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(sourceList.map { popularMangaFromPair(it.first, it.second) }, false)

    private fun popularMangaFromPair(name: String, sourceurl: String): SManga = SManga.create().apply {
        title = name
        url = mangaSlug(sourceurl)
    }

    // Library entries from before slugs hold the absolute series URL, often on a dead host;
    // getMangaUpdate hands them back as slugs
    protected open fun mangaSlug(url: String): String = url.trimEnd('/').substringAfterLast('/')

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    // Romaji titles are only in the slugs
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val slugQuery = query.trim().replace(' ', '-')
        val mangas = sourceList.filter { (name, mangaUrl) ->
            name.contains(query, ignoreCase = true) ||
                mangaUrl.toHttpUrl().pathSegments.getOrNull(1)?.contains(slugQuery, ignoreCase = true) == true
        }.map { (name, mangaUrl) ->
            popularMangaFromPair(name, mangaUrl)
        }
        return MangasPage(mangas, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val path = url.encodedPath.removeSuffix("/")
        return sourceList.firstOrNull { it.second.toHttpUrl().encodedPath.removeSuffix("/") == path }
            ?.let { (name, mangaUrl) -> popularMangaFromPair(name, mangaUrl) }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${mangaSlug(manga.url)}/"

    // Chapters from before paths hold the absolute URL, often on a dead host
    override fun getChapterUrl(chapter: SChapter): String = baseUrl + chapterPath(chapter.url)

    private fun chapterPath(url: String): String = if (url.startsWith("http")) url.toHttpUrl().encodedPath else url

    // Details and chapters come from the same page
    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val details = mangaDetailsParse(document).apply { url = mangaSlug(manga.url) }
        return SMangaUpdate(details, chapterListParse(document))
    }

    // Sites of the network move one at a time to a layout with /series/ and /chapters/ URLs;
    // their old /manga/ URLs redirect to it
    open fun mangaDetailsParse(document: Document): SManga = SManga.create().apply {
        val series = document.selectFirst("section.series-overview")
        if (series != null) {
            title = series.selectFirst("h1")!!.text()
            description = series.selectFirst(".series-description")?.textOrNull()
            thumbnailUrl = series.selectFirst(".series-cover img")?.attrOrNull("abs:src")
            genres = series.select(".genre-list a").map { it.text() }
            status = when (series.selectFirst(".series-facts dt:containsOwn(Status) + dd")?.text()) {
                "publishing" -> SManga.Status.ONGOING
                "finished" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            }
            return@apply
        }
        val info = document.selectFirst("div.bg-bg-secondary > div.px-6 > div.flex-col")?.textOrNull()
        title = document.selectFirst("div.container > h1")!!.text()
        description = info?.substringAfter("Description")?.trim()
        thumbnailUrl = document.selectFirst("div.flex > img")?.attrOrNull("abs:src")
    }

    open fun chapterListSelector(): String = "div.w-full > div.bg-bg-secondary > div.grid, #chapter-entries li[data-chapter-entry] > a"

    open fun chapterFromElement(element: Element): SChapter = SChapter.create().apply {
        if (element.hasAttr("href")) {
            name = element.selectFirst(".chapter-row-copy")!!.text()
            setUrlWithoutDomain(element.absUrl("href"))
            dateUpload = Instant.tryParse(element.selectFirst("time")?.attr("datetime"))
            return@apply
        }
        val link = element.selectFirst(".col-span-4 > a")!!
        val subtitle = element.selectFirst(".text-xs:not(a)")?.textOrNull()
        name = listOfNotNull(link.text(), subtitle).joinToString(" - ")
        setUrlWithoutDomain(link.absUrl("href"))
    }

    private fun chapterListParse(document: Document): List<SChapter> = document.select(chapterListSelector()).map { chapterFromElement(it) }

    override suspend fun getPageList(chapter: SChapter): List<Page> = pageListParse(client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup())

    // First page in src, the lazy-loaded rest in data-src
    open fun pageListParse(document: Document): List<Page> = document.select("img.js-page:not(noscript img), img.pages__img, figure.page-slot > img")
        .mapIndexed { index, img -> Page(index, imageUrl = img.attrOrNull("abs:data-src") ?: img.absUrl("src")) }
}
