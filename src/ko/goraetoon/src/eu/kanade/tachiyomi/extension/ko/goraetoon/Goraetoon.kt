package eu.kanade.tachiyomi.extension.ko.goraetoon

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
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import java.io.IOException
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Source
abstract class Goraetoon : KeiSource() {
    override fun OkHttpClient.Builder.configureClient() = addNetworkInterceptor(::catalogueCacheInterceptor)

    // Every list, search and details call reads these files of several megabytes, which are sent no-cache
    private fun catalogueCacheInterceptor(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.code != 200 || "/catalog-data/" !in response.request.url.encodedPath) return response
        return response.newBuilder()
            .header("Cache-Control", "max-age=600")
            .removeHeader("Pragma")
            .build()
    }

    // Best effort: the hub lives on its own domain, so a failure there must not break the site itself,
    // which keeps the configured url. A domain the site has just left redirects to the next one.
    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> = try {
        val url = DOMAIN_REGEX.find(client.get(HUB_URL, Fetch.DOCUMENT).body.string())?.value
        if (url == null) emptyList() else listOf(client.get(url, Fetch.DOCUMENT).use { it.request.url.toString() }.removeSuffix("/"))
    } catch (_: IOException) {
        emptyList()
    }

    // The site has no list pages: its script filters and sorts these catalogue files, one per status.
    private suspend fun getCatalogue(): List<SeriesDto> = CATEGORIES.flatMap { category ->
        client.get("$baseUrl/catalog-data/webtoon-$category.json", Fetch.XHR).parseAs<List<SeriesDto>>()
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(Order(Order.POPULAR)))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(Order(Order.LATEST)))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val found = getCatalogue().filter { it.matches(query) }
        val list = filters.filterIsInstance<ListFilter>().fold(found) { acc, filter -> filter.applyFilter(acc) }
        return MangasPage(
            mangas = list.drop((page - 1) * PAGE_SIZE).take(PAGE_SIZE).map { it.toSManga() },
            hasNextPage = page * PAGE_SIZE < list.size,
        )
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/catalog-data/options.json", Fetch.XHR).parseAs()

    override fun getFilterList(data: JsonElement?): FilterList = data?.parseAs<OptionsDto>()?.let { getFilters(it) } ?: FilterList(Order())

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/webtoon/${manga.url}.html"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        // The number in the domain changes every few days, but not in the links shared before
        if ("grtoon" !in url.host || url.pathSegments.size < 2) return null
        val section = url.pathSegments[0]
        if (section != "webtoon" && section != "webtoons") return null
        val id = url.pathSegments[1].removeSuffix(".html")
        return getMangaUpdate(SManga(url = id, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = { if (fetchDetails) parseDetails(manga, document) else manga },
            chapters = { if (fetchChapters) document.toChapters() else chapters },
        )
    }

    // Everything but the status is on the page, but the page never marks a series completed, so take the
    // catalogue entry (same fields as browse) and add the description the page carries.
    private suspend fun parseDetails(manga: SManga, document: Document): SManga {
        val result = getCatalogue().firstOrNull { it.id == manga.url }?.toSManga() ?: document.toSManga(manga.url)
        return result.apply {
            val synopsis = document.select(".work-meta > p").firstOrNull { it.classNames().isEmpty() }?.text()
            description = MarkdownDescription.Builder().description(synopsis).build()
        }
    }

    private fun Document.toSManga(id: String): SManga {
        val detail = selectFirst("article.work-detail")!!
        return SManga(
            url = id,
            title = detail.selectFirst("h1")!!.text(),
            thumbnailUrl = detail.attr("data-work-cover"),
            author = selectFirst(".author-meta")?.text()?.substringAfter(":").toAuthor(),
            genres = select(".tag-list .tag-badge:not(.day-badge)").map { it.text() },
            contentRating = selectFirst(".age-rating-badge")?.text().toContentRating(),
            readingMode = SManga.ReadingMode.LongStrip,
        )
    }

    private fun Document.toChapters(): List<SChapter> = select("a.episode-row").mapNotNull { row ->
        val href = row.absUrl("href")
        val name = row.selectFirst(".episode-title-line strong")?.text()
        if ("/webtoons/" !in href || name == null) return@mapNotNull null
        SChapter(
            // The app strips the series title it repeats from the chapter name
            url = href.substringAfter("/webtoons/").removeSuffix(".html"),
            name = name,
            volume = VOLUME_REGEX.find(name)?.groupValues?.get(1)?.toIntOrNull(),
            number = row.attr("data-episode-no").toDoubleOrNull() ?: -1.0,
            dateUpload = DateTimeFormatter.ISO_LOCAL_DATE.tryParseDate(row.selectFirst(".episode-meta-line")?.text().orEmpty(), SEOUL),
        )
    }

    override val supportsRelatedMangas get() = true

    // The author's other works
    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val imageHost = document.selectFirst("article.work-detail")?.attr("data-work-cover")?.toHttpUrlOrNull()?.resolve("/")
        return document.select(".related-works-card").mapNotNull { card ->
            val href = card.absUrl("href").toHttpUrlOrNull() ?: return@mapNotNull null
            val title = card.selectFirst("strong")?.text()
            if (href.pathSegments.size < 2 || title == null) return@mapNotNull null
            SManga(
                url = href.pathSegments[1].removeSuffix(".html"),
                title = title,
                thumbnailUrl = card.selectFirst("img[o_src]")?.attr("o_src")?.let { imageHost?.resolve(it)?.toString() },
            )
        }
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/webtoons/${chapter.url}.html"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val imageHost = document.imageHost()
        return document.select(".viewer-images img[o_src]").mapIndexed { index, image ->
            Page(index, imageUrl = imageHost.resolve(image.attr("o_src"))!!.toString())
        }
    }

    // The viewer declares the image host in an inline script; its path-only o_src values resolve against it
    private fun Document.imageHost(): HttpUrl {
        val script = selectFirst("script:containsData(__IMAGE_HOST)")!!.data()
        return IMAGE_HOST_REGEX.find(script)!!.groupValues[1].replace("\\/", "/").toHttpUrl()
    }

    companion object {
        // The site's own page of links, always up to date
        private const val HUB_URL = "https://goraetoonurl.com"
        private const val PAGE_SIZE = 24
        private val CATEGORIES = listOf("ongoing", "completed")
        private val DOMAIN_REGEX = Regex("""https://[\w-]+\.grtoon\.com""")
        private val IMAGE_HOST_REGEX = Regex("""__IMAGE_HOST\s*=\s*['"]([^'"]+)['"]""")
        private val VOLUME_REGEX = Regex("""(\d+)\s*권""")
        private val SEOUL = ZoneId.of("Asia/Seoul")
    }
}
