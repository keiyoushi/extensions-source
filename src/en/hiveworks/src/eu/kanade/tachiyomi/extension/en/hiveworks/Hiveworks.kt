package eu.kanade.tachiyomi.extension.en.hiveworks

import android.net.Uri
import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.minutes

/**
 * Code that used to handle Saturday Morning Breakfast Comics has been split to its
 * own separate extension at eu.kanade.tachiyomi.extension.en.saturdaymorningbreakfastcomics
 */
@Source
abstract class Hiveworks : KeiSource() {
    // Client

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = connectTimeout(1.minutes)
        .readTimeout(1.minutes)
        .retryOnConnectionFailure(true)
        .followRedirects(true)

    // Popular

    override suspend fun getPopularMangaList(page: Int): MangasPage = comicBlocksParse(client.get(baseUrl, Fetch.DOCUMENT))

    private fun comicBlocksParse(response: Response): MangasPage {
        val document = response.asJsoup()

        val mangas = document.select(POPULAR_MANGA_SELECTOR).filterNot {
            val url = it.select("a.comiclink").first()!!.attr("abs:href")
            url.contains("sparklermonthly.com") || url.contains("explosm.net") || url.contains("johnnywander.com") || url.contains("dumbingofage.com") // Filter Unsupported Comics
        }.map { element ->
            mangaFromElement(element)
        }

        return MangasPage(mangas, false)
    }

    // Latest

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val day = LocalDate.now().dayOfWeek.name.lowercase(Locale.US)
        return comicBlocksParse(client.get("$baseUrl/home/update-day/$day", Fetch.DOCUMENT))
    }

    // Search
    // Source's website doesn't appear to have a search function; so searching locally

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val targets = searchTargets(baseUrl, filters)
        val mangas = searchResults(targets, query, filters) { url -> client.get(url, Fetch.DOCUMENT).parseSearchPage() }
        return MangasPage(mangas, false)
    }

    override fun getMangaUrl(manga: SManga): String = manga.url

    override fun getChapterUrl(chapter: SChapter): String = chapter.url

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) fetchMangaDetails(manga) else manga },
        chapters = { if (fetchChapters) fetchChapterList(manga) else chapters },
    )

    // Details
    // Fetches details by calling home page again and using the existing url to find the correct comic

    private suspend fun fetchMangaDetails(manga: SManga): SManga {
        val document = getWithErrors(baseUrl).asJsoup()
        return document.select(POPULAR_MANGA_SELECTOR)
            .firstOrNull { manga.url == it.select("a.comiclink").first()!!.attr("abs:href") }
            ?.let { mangaFromElement(it) } ?: manga
    }

    // Chapters

    private suspend fun fetchChapterList(manga: SManga): List<SChapter> {
        if (manga.status == SManga.Status.LICENSED) throw Exception("Licensed - No chapters to show")

        val uri = Uri.parse(manga.url).buildUpon()
        when {
            "sssscomic" in uri.toString() -> uri.appendQueryParameter("id", "archive")

            // sssscomic uses query string in url
            "awkwardzombie" in uri.toString() -> uri.appendPath("awkward-zombie").appendPath("archive")

            "smbc-comics" in uri.toString() -> throw Exception("Migrate to the Saturday Morning Breakfast Comics extension to read this comic")

            else -> {
                uri.appendPath("comic")
                uri.appendPath("archive")
            }
        }
        return chapterListParse(getWithErrors(uri.toString()))
    }

    private fun chapterListParse(response: Response): List<SChapter> {
        val url = response.request.url.toString()
        when {
            "witchycomic" in url -> return witchyChapterListParse(response)
            "sssscomic" in url -> return ssssChapterListParse(response)
            "awkwardzombie" in url -> return awkwardzombieChapterListParse(response)
        }
        val document = response.asJsoup()
        val baseUrl = document.select("div script").html().substringAfter("href='").substringBefore("'")
        val elements = document.select(CHAPTER_LIST_SELECTOR)
        if (elements.isNullOrEmpty()) throw Exception("This comic has a unsupported chapter list")
        val chapters = mutableListOf<SChapter>()
        for (i in 1 until elements.size) {
            chapters.add(createChapter(elements[i], baseUrl))
        }
        when {
            "checkpleasecomic" in url -> chapters.retainAll { it.name.endsWith("01") || it.name.endsWith(" 1") }
        }
        chapters.reverse()
        return chapters
    }

    private fun createChapter(element: Element, baseUrl: String?) = SChapter.create().apply {
        name = element.text().substringAfter("-").trim()
        url = baseUrl + element.attr("value")
        dateUpload = DATE_FORMATTER.tryParseDate(element.text().substringBefore("-").trim())
    }

    // Pages

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val response = client.get(chapter.url, Fetch.DOCUMENT)
        val url = response.request.url
        val document = response.asJsoup()
        val pages = mutableListOf<Page>()

        document.select("div#cc-comicbody img").forEach {
            pages.add(Page(pages.size, imageUrl = it.attr("src")))
        }

        // Site specific pages can be added here
        when {
            "sssscomic" in url.toString() -> {
                val urlPath = document.select("img.comicnormal").attr("src")
                val urlimg = url.resolve("../../$urlPath").toString()
                pages.add(Page(pages.size, imageUrl = urlimg))
            }
            else -> { /*Do Nothing*/ }
        }

        return pages
    }

    // Filters

    override fun getFilterList(data: JsonElement?) = FilterList(
        UpdateDay(),
        RatingFilter(),
        GenreFilter(),
        TitleFilter(),
        SortFilter(),
        Filter.Separator(),
        Filter.Header("Extra Lists (only Sort By applies to these lists)"),
        OriginalsFilter(),
        KidsFilter(),
        CompletedFilter(),
        HiatusFilter(),
    )

    // Other Code

    private fun awkwardzombieChapterListParse(response: Response): List<SChapter> {
        val chapters = mutableListOf<SChapter>()
        response.asJsoup().select("div.archive-line").forEach {
            chapters.add(
                SChapter.create().apply {
                    val chapterNumber = it.select(".archive-date").text().substringAfter("#").substringBefore(",")
                    this.chapterNumber = chapterNumber.toFloat()
                    name = "#$chapterNumber ${it.select("div.archive-title").text()} (${it.select(".archive-game").text()})"
                    url = it.select("a").attr("abs:href")
                    dateUpload = AWKWARDZOMBIE_DATE_FORMAT.tryParseDate(it.select(".archive-date").text().substringAfter(", "))
                },
            )
        }
        return chapters
    }

    // Gets the chapter list for witchycomic
    private fun witchyChapterListParse(response: Response): List<SChapter> {
        val document = response.asJsoup()
        val elements = document.select(".cc-storyline-pagethumb a")
        if (elements.isNullOrEmpty()) throw Exception("This comic has a unsupported chapter list")
        val chapters = mutableListOf<SChapter>()
        for (i in 1 until elements.size) {
            val chapter = SChapter.create()
            chapter.name = "Page " + i
            chapter.url = elements[i].attr("href")
            // Date upload isn't available for witchy, unfortunately. As a
            // workaround to ensure notifications work, use system time.
            chapter.dateUpload = System.currentTimeMillis()
            chapters.add(chapter)
        }
        chapters.retainAll { it.url.contains("page-") }
        chapters.reverse()
        return chapters
    }

    /**
     * Gets the chapter list for sssscomic - based on work by roblabla for witchycomic
     *
     */
    private fun ssssChapterListParse(response: Response): List<SChapter> {
        val requestUrl = response.request.url
        val document = response.asJsoup()
        // Gets the adventure div's
        val advDiv = document.select("div[id^=adv]")
        val chapters = mutableListOf<SChapter>()
        // Iterate through the Div's
        for (i in 1 until advDiv.size + 1) {
            val elements = document.select("#adv${i}Div a")
            if (elements.isNullOrEmpty()) throw Exception("This comic has a unsupported chapter list")
            for (c in 0 until elements.size) {
                val chapter = SChapter.create()
                // Adventure No. and Page No. for chapter name
                chapter.name = "Adventure $i - Page ${elements[c].text()}"
                // Uses relative paths so need to combine the initial host with the path
                val urlPath = elements[c].attr("href")
                chapter.url = requestUrl.resolve("../../$urlPath").toString()
                // use system time as the date of the chapters are per page and takes to long to pull each one.
                chapter.dateUpload = System.currentTimeMillis()
                chapters.add(chapter)
            }
        }
        chapters.retainAll { it.url.contains("page") }
        chapters.reverse()
        return chapters
    }

    // Used to throw custom error codes for http codes
    private suspend fun getWithErrors(url: String): Response {
        val response = client.get(url, Fetch.DOCUMENT, ensureSuccess = false)
        if (!response.isSuccessful) {
            response.close()
            when (response.code) {
                404 -> throw Exception("This comic has a unsupported chapter list")
                else -> throw Exception("HiveWorks Comics HTTP Error ${response.code}")
            }
        }
        return response
    }

    companion object {
        private val DATE_FORMATTER = DateTimeFormatter.ofPattern("[MMMM][MMM] d, yyyy", Locale.US)
        private val AWKWARDZOMBIE_DATE_FORMAT = DateTimeFormatter.ofPattern("M-d-yy", Locale.US)

        private const val POPULAR_MANGA_SELECTOR = "div.comicblock"
        private const val CHAPTER_LIST_SELECTOR = "select[name=comic] option"
    }
}

internal fun searchTargets(baseUrl: String, filters: FilterList): List<Pair<String, Boolean>> {
    val extraLists = filters.filterIsInstance<ExtraListFilter>().filter { it.state }
    if (extraLists.isNotEmpty()) {
        return extraLists.map { "$baseUrl/${it.path}" to (it is OriginalsFilter) }
    }

    val uriFilters = filters.filterIsInstance<UriFilter>().filter { it.isActive }
    if (uriFilters.isNotEmpty()) {
        val url = baseUrl.toHttpUrl().newBuilder().addPathSegment("home")
        uriFilters.forEach { it.addToUri(url) }
        return listOf(url.toString() to false)
    }

    return listOf(
        baseUrl to false,
        "$baseUrl/completed" to false,
        "$baseUrl/hiatus" to false,
        "$baseUrl/kids" to false,
        "$baseUrl/originals" to true,
    )
}

internal const val MAX_SEARCH_PAGE_BYTES = 2L * 1024 * 1024

internal fun Response.parseSearchPage(): Document = use {
    if (body.source().request(MAX_SEARCH_PAGE_BYTES + 1)) {
        throw IOException("Hiveworks search page exceeds 2 MiB")
    }
    asJsoup()
}

internal suspend fun searchResults(
    targets: List<Pair<String, Boolean>>,
    query: String,
    filters: FilterList,
    fetch: suspend (String) -> Document,
): List<SManga> {
    var firstFailure: Exception? = null
    val pages = targets.mapNotNull { (url, isOriginals) ->
        val document = try {
            fetch(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (firstFailure == null) firstFailure = e
            return@mapNotNull null
        }
        document.select(if (isOriginals) "div.originalsblock" else "div.comicblock")
            .filter { it.text().contains(query, ignoreCase = true) }
            .map { if (isOriginals) searchOriginalMangaFromElement(it) else mangaFromElement(it) }
    }
    if (pages.isEmpty()) firstFailure?.let { throw it }

    val mangas = pages.flatten().distinctBy { it.url }
    val sort = filters.filterIsInstance<SortFilter>().firstOrNull { it.isActive }
    if (sort != null && filters.none { it is ExtraListFilter && it.state }) return mangas

    val byTitle = compareBy<SManga, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
    val order = if (sort != null && sort.vals[sort.state].first == "z-a") byTitle.reversed() else byTitle
    return mangas.sortedWith(order.thenBy { it.url })
}

private fun searchOriginalMangaFromElement(element: Element): SManga {
    val header = element.select("div.header").text()
    val author = header.substringAfterLast(" by ", "").ifEmpty { null }
    return SManga(
        url = element.selectFirst("a")!!.attr("href"),
        title = header.substringBeforeLast(" by "),
        thumbnailUrl = element.select("img").getOrNull(1)?.absUrl("src"),
        author = author,
        artist = author,
        description = element.select("div.description").text(),
    )
}

// Existing library entries use the absolute comic URL as their identifier.
@Suppress("KeiAbsoluteStoredUrl")
private fun mangaFromElement(element: Element): SManga {
    val artist = element.select("h2").text().removePrefix("by").trim()
    return SManga(
        url = element.selectFirst("a.comiclink")!!.absUrl("href"),
        title = element.select("h1").text(),
        thumbnailUrl = element.select("img").attr("abs:src"),
        artist = artist,
        author = artist,
        description = element.select("div.description").text(),
        genres = element.select("div.comicrating").eachText(),
    )
}
