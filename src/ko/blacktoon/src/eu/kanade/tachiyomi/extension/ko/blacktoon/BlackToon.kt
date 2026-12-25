package eu.kanade.tachiyomi.extension.ko.blacktoon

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.selectLast
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response

@Source
abstract class BlackToon : KeiSource() {
    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> {
        val url = client.get(HUB_URL, Fetch.DOCUMENT).asJsoup().selectFirst("a[href*=blacktoon]")!!.absUrl("href")
        // A domain the site has just left redirects to the next one
        return listOf(client.get(url, Fetch.DOCUMENT).use { it.request.url.toString() })
    }

    // Data scripts, chapter lists and images are served from separate hosts that the site
    // declares in this script. The ones in the inline scripts of its pages are out of date.
    private suspend fun getConfig(): Map<String, String> = VARIABLE_REGEX
        .findAll(client.get("$baseUrl/data/config.js", Fetch.SCRIPT).body.string())
        .associate { it.groupValues[1] to it.groupValues[2] }

    private val Map<String, String>.imageHost get() = getValue("img_domain").toHttpUrl()

    // The site has no list pages: its script filters and sorts these two files of several megabytes. Their CDN keeps
    // them for 4 hours, unless they are asked for with the time of the last update, as the site does.
    private suspend fun getCatalogue(config: Map<String, String>): List<SeriesItem> = listOf(0, 1).flatMap { index ->
        client.get("${config.getValue("inc_url2")}/webtoon_$index.js?s=${config.getValue("servtime")}", Fetch.SCRIPT)
            .parseScript<List<SeriesItem>>()
            .onEach { it.isCompleted = index == 0 }
    }

    private inline fun <reified T> Response.parseScript(): T = parseAs { it.substringAfter(" = ").removeSuffix(";") }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(Order(Order.POPULAR)))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(Order(Order.LATEST)))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val config = getConfig()
        val found = getCatalogue(config).filter { it.matches(query) }
        val list = filters.filterIsInstance<ListFilter>().fold(found) { list, filter -> filter.applyFilter(list) }
        return MangasPage(
            mangas = list.drop((page - 1) * PAGE_SIZE).take(PAGE_SIZE).map { it.toSManga(config.imageHost) },
            hasNextPage = page * PAGE_SIZE < list.size,
        )
    }

    override fun getFilterList(data: JsonElement?) = getFilters()

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/webtoon/${manga.url}.html"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        // The number in the domain changes every few days, but not in the links shared before
        if ("blacktoon" !in url.host || url.pathSegments.size < 2) return null
        val (section, id) = url.pathSegments
        if (section != "webtoon" && section != "webtoons") return null
        return getMangaUpdate(SManga(url = id.removeSuffix(".html"), title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) fetchDetails(manga) else manga },
        chapters = { if (fetchChapters) fetchChapterList(manga) else chapters },
    )

    private suspend fun fetchDetails(manga: SManga): SManga {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val config = getConfig()
        return getCatalogue(config).first { it.id == manga.url }.toSManga(config.imageHost).apply {
            description = MarkdownDescription.Builder().description(document.selectLast("p.mt-2")?.text()).build()
        }
    }

    private suspend fun fetchChapterList(manga: SManga): List<SChapter> {
        val config = getConfig()
        val chapters = client.get("${config.getValue("inc_url1")}/data/toonlist/${manga.url}.js?v=${config.getValue("servtime")}", Fetch.SCRIPT)
            .parseScript<List<Chapter>>()
        // When a season or a side story starts over at 1, its numbers go on from the last one
        var last = 0.0
        var offset = 0.0
        var started = false
        return chapters.map { chapter ->
            val number = chapter.number ?: return@map chapter.toSChapter(manga.url, Double.NaN)
            if (number <= 1) {
                if (started && last - offset > 1) offset = last
                started = true
            }
            // Some series then go back to counting from their first chapter
            last = if (number > last) number else number + offset
            chapter.toSChapter(manga.url, last)
        }.asReversed()
    }

    override val supportsRelatedMangas get() = true

    // The author's other works
    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val imageHost = getConfig().imageHost
        return document.select("#exampleModal a.toon-link").map { element ->
            SManga(
                url = element.absUrl("href").toHttpUrl().pathSegments[1].removeSuffix(".html"),
                title = element.selectFirst("h3")!!.text(),
                thumbnailUrl = element.selectFirst("img[o_src~=.]")?.let { imageHost.resolve(it.attr("o_src"))!!.toString() },
            )
        }
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/webtoons/${chapter.url}.html"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val imageHost = getConfig().imageHost
        return document.select("#toon_content_imgs img").mapIndexed { index, image ->
            Page(index, imageUrl = imageHost.resolve(image.attr("o_src"))!!.toString())
        }
    }

    companion object {
        // The site's own page of links, always up to date
        private const val HUB_URL = "https://blackurls.com"
        private const val PAGE_SIZE = 24
        private val VARIABLE_REGEX = Regex("""(\w+)\s*=\s*["']([^"']*)""")
    }
}
