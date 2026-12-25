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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.selectLast
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.OkHttpClient
import kotlin.math.min
import kotlin.random.Random

@Source
abstract class BlackToon : KeiSource() {
    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> {
        val url = client.get(HUB_URL, Fetch.DOCUMENT).asJsoup().selectFirst("a[href*=blacktoon]")!!.absUrl("href")
        // A domain the site has just left redirects to the next one
        return listOf(client.get(url, Fetch.DOCUMENT).use { it.request.url.toString() })
    }

    private var db: List<SeriesItem>? = null
    private val dbMutex = Mutex()

    private suspend fun getDb(): List<SeriesItem> = db ?: dbMutex.withLock {
        db ?: fetchDb().also { db = it }
    }

    // Data scripts, chapter lists and images are served from separate hosts that the site
    // declares in /data/config.js. The ones in the inline scripts of its pages are out of date.
    private class Hosts(val toonList: String, val webtoon: String, val image: String)

    private var hosts: Hosts? = null
    private val hostsMutex = Mutex()

    private suspend fun getHosts(): Hosts = hosts ?: hostsMutex.withLock {
        hosts ?: run {
            val config = client.get("$baseUrl/data/config.js", Fetch.SCRIPT).body.string()
            Hosts(
                toonList = INC_URL1_REGEX.find(config)!!.groupValues[1],
                webtoon = INC_URL2_REGEX.find(config)!!.groupValues[1],
                image = IMG_DOMAIN_REGEX.find(config)!!.groupValues[1].removeSuffix("/") + "/",
            )
        }.also { hosts = it }
    }

    private suspend fun fetchDb(): List<SeriesItem> {
        val hosts = getHosts()
        return listOf(0, 1).flatMap { listIdx ->
            client.get("${hosts.webtoon}/webtoon_$listIdx.js", Fetch.SCRIPT)
                .body.string()
                .substringAfter(" = ")
                .removeSuffix(";")
                .parseAs<List<SeriesItem>>()
                .onEach { it.listIndex = listIdx }
        }
    }

    private suspend fun List<SeriesItem>.getPageChunk(page: Int): MangasPage = MangasPage(
        mangas = subList((page - 1) * 24, min(page * 24, size))
            .map { it.toSManga(getHosts().image) },
        hasNextPage = (page + 1) * 24 <= size,
    )

    override suspend fun getPopularMangaList(page: Int): MangasPage = getDb().sortedByDescending { it.hot }.getPageChunk(page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = getDb().sortedByDescending { it.updatedAt }.getPageChunk(page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        var list = getDb()

        if (query.isNotBlank()) {
            val stdQuery = query.trim()
            list = list.filter {
                it.name.contains(stdQuery, true) ||
                    it.author.contains(stdQuery, true)
            }
        }

        filters.filterIsInstance<ListFilter>().forEach {
            list = it.applyFilter(list)
        }

        return list.getPageChunk(page)
    }

    override fun getFilterList(data: JsonElement?) = getFilters()

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/webtoon/${manga.url}.html"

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
        return SManga.create().apply {
            title = manga.title
            description = document.selectLast("p.mt-2")?.text()
            thumbnailUrl = document.selectFirst("img.thumb2[o_src]")?.let { getHosts().image + it.attr("o_src") }
                ?: manga.thumbnailUrl
            status = manga.status
        }
    }

    private suspend fun fetchChapterList(manga: SManga): List<SChapter> {
        val url = "${getHosts().toonList}/data/toonlist/${manga.url}.js?v=${"%.17f".format(Random.nextDouble())}"

        val data = client.get(url, Fetch.SCRIPT).parseAs<List<Chapter>> {
            it.substringAfter(" = ").removeSuffix(";")
        }

        return data.map { it.toSChapter(manga.url) }.reversed()
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/webtoons/${chapter.url}.html"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val imageHost = getHosts().image

        return document.select("#toon_content_imgs img").mapIndexed { i, img ->
            Page(i, imageUrl = imageHost + img.attr("o_src"))
        }
    }

    companion object {
        // The site's own page of links, always up to date
        private const val HUB_URL = "https://blackurls.com"
        private val INC_URL1_REGEX = Regex("""inc_url1\s*=\s*"([^"]+)"""")
        private val INC_URL2_REGEX = Regex("""inc_url2\s*=\s*"([^"]+)"""")
        private val IMG_DOMAIN_REGEX = Regex("""var img_domain\s*=\s*"([^"]+)"""")
    }
}
