package eu.kanade.tachiyomi.extension.en.mangahere

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.unpacker.Unpacker
import keiyoushi.network.Fetch
import keiyoushi.network.addCookie
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.textOrNull
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

@Source
abstract class Mangahere : KeiSource() {
    override fun OkHttpClient.Builder.configureClient() = apply {
        addCookie("isAdult" to "1")
        rateLimit(1, 2.seconds) {
            it.host == baseUrl.toHttpUrl().host && !it.encodedPath.endsWith("/chapterfun.ashx")
        }
    }

    private val mobileUrl get() = "https://m.${baseUrl.toHttpUrl().topPrivateDomain()}"

    override suspend fun getPopularMangaList(page: Int): MangasPage = getDirectory("$baseUrl/directory/$page.htm")

    override suspend fun getLatestMangaList(page: Int): MangasPage = getDirectory("$baseUrl/directory/$page.htm?latest")

    private suspend fun getDirectory(url: String): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select(".manga-list-1-list li").map { element ->
            val link = element.selectFirst("a")!!
            SManga(
                url = link.absUrl("href").toHttpUrl().encodedPath,
                title = link.attr("title"),
                thumbnailUrl = element.selectFirst("img.manga-list-1-cover")?.absUrl("src"),
            )
        }
        return MangasPage(mangas, document.hasNextPage())
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/search".toHttpUrl().newBuilder()

        filters.forEach { filter ->
            when (filter) {
                is TypeList -> url.addEncodedQueryParameter("type", types[filter.values[filter.state]].toString())

                is CompletionList -> url.addEncodedQueryParameter("st", filter.state.toString())

                is RatingList -> {
                    url.addEncodedQueryParameter("rating_method", "gt")
                    url.addEncodedQueryParameter("rating", filter.state.toString())
                }

                is GenreList -> {
                    url.addEncodedQueryParameter("genres", filter.state.filter { it.isIncluded() }.joinToString(",") { it.id.toString() })
                    url.addEncodedQueryParameter("nogenres", filter.state.filter { it.isExcluded() }.joinToString(",") { it.id.toString() })
                }

                is ArtistFilter -> {
                    url.addEncodedQueryParameter("artist_method", "cw")
                    url.addEncodedQueryParameter("artist", filter.state)
                }

                is AuthorFilter -> {
                    url.addEncodedQueryParameter("author_method", "cw")
                    url.addEncodedQueryParameter("author", filter.state)
                }

                is YearFilter -> {
                    url.addEncodedQueryParameter("released_method", "eq")
                    url.addEncodedQueryParameter("released", filter.state)
                }

                else -> {}
            }
        }

        url.addEncodedQueryParameter("page", page.toString())
            .addQueryParameter("title", query)
            .addEncodedQueryParameter("sort", null)
            .addEncodedQueryParameter("stype", "1")
            .addEncodedQueryParameter("name", null)

        val document = client.get(url.build(), Fetch.DOCUMENT).asJsoup()
        val mangas = document.select(".manga-list-4-list > li").map { element ->
            val link = element.selectFirst(".manga-list-4-item-title > a")!!
            SManga(
                url = link.absUrl("href").toHttpUrl().encodedPath,
                title = link.attr("title"),
                thumbnailUrl = element.selectFirst("img.manga-list-4-cover")?.absUrl("src"),
            )
        }
        return MangasPage(mangas, document.hasNextPage())
    }

    private fun Document.hasNextPage() = selectFirst("div.pager-list-left a:last-child") != null

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.topPrivateDomain() != baseUrl.toHttpUrl().topPrivateDomain()) return null
        if (url.pathSegments.firstOrNull() != "manga") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        val mangaUrl = "/manga/$slug/"
        val document = client.get(baseUrl + mangaUrl, Fetch.DOCUMENT).asJsoup()
        // Removed series redirect to the search page
        if (document.location().toHttpUrl().pathSegments.first() != "manga") return null
        return mangaDetailsFromDocument(mangaUrl, document).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            mangaDetailsFromDocument(manga.url, document),
            document.select("ul.detail-main-list > li").map(::chapterFromElement),
        )
    }

    private fun mangaDetailsFromDocument(url: String, document: Document): SManga {
        val info = document.selectFirst(".detail-info-right")!!
        val score = info.selectFirst(".item-score")?.text()?.toDoubleOrNull()?.takeIf { it > 0 }
        return SManga(
            url = url,
            title = info.selectFirst(".detail-info-right-title-font")!!.text(),
            thumbnailUrl = document.selectFirst("img.detail-info-cover-img")?.absUrl("src"),
            author = info.select(".detail-info-right-say > a").joinToString { it.text() }.ifEmpty { null },
            status = when (info.selectFirst(".detail-info-right-title-tip")?.text()?.lowercase()) {
                "ongoing" -> SManga.Status.ONGOING
                "completed" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            genres = info.select(".detail-info-right-tag-list > a").map { it.text() },
            description = MarkdownDescription.Builder()
                .description(info.selectFirst(".fullcontent")?.textOrNull())
                .build(),
            rating = SManga.Rating.of(score, max = 5),
        )
    }

    private fun chapterFromElement(element: Element): SChapter {
        val link = element.selectFirst("a")!!
        return SChapter(
            url = link.absUrl("href").toHttpUrl().encodedPath,
            name = link.selectFirst("p.title3")!!.text(),
            dateUpload = link.selectFirst("p.title2")?.text()?.let(::parseChapterDate) ?: 0L,
        )
    }

    private fun parseChapterDate(date: String): Long {
        val day = when {
            "Today" in date || " ago" in date -> LocalDate.now()
            "Yesterday" in date -> LocalDate.now().minusDays(1)
            else -> return dateFormat.tryParseDate(date)
        }
        return day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    // The mobile reader serves the whole chapter at once and keeps series taken down on the desktop site,
    // but carries no adult series
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = mobileUrl.toHttpUrl().newBuilder()
            .addPathSegment("roll_manga")
            .addPathSegments(chapter.url.removePrefix("/manga/").substringBeforeLast("/"))
            .addPathSegment("")
            .build()
        val response = client.get(url, Fetch.DOCUMENT, ensureSuccess = false)
        // Series the mobile site lacks answer 404, chapters it lacks redirect elsewhere
        if (response.code == 404 || response.request.url.pathSegments.first() != "roll_manga") {
            response.close()
            return getDesktopPageList(chapter)
        }
        if (!response.isSuccessful) {
            response.close()
            throw HttpException(response.code)
        }
        return response.asJsoup()
            .select("img[data-original]")
            .ifEmpty { error("No images found on the mobile reader page") }
            .mapIndexed { index, img -> Page(index, imageUrl = img.absUrl("data-original")) }
    }

    private suspend fun getDesktopPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val link = document.location()
        val html = document.html()
        val script = document.selectFirst("script:containsData(function(p,a,c,k,e,d))")?.data()
            ?.let(Unpacker::unpack)
            ?: error(UNAVAILABLE_MESSAGE)

        // Long strip chapters list their images in the page
        if ("newImgs" in script) {
            return stripImageRegex.findAll(script.substringAfter("newImgs").substringBefore("]"))
                .mapIndexed { index, match -> Page(index, imageUrl = "https:${match.groupValues[1]}") }
                .toList()
                .dropLastIfBroken()
        }

        val secretKey = keyCharRegex.findAll(guidKeyRegex.find(script)!!.groupValues[1])
            .joinToString("") { it.groupValues[1] }
        val chapterId = chapterIdRegex.find(html)!!.groupValues[1]
        val pageCount = imageCountRegex.find(html)!!.groupValues[1].toInt()
        val chapterFunUrl = link.toHttpUrl().resolve("chapterfun.ashx")!!

        return (1..pageCount).map { page ->
            val pageUrl = chapterFunUrl.newBuilder()
                .addQueryParameter("cid", chapterId)
                .addQueryParameter("page", page.toString())
                .addQueryParameter("key", secretKey)
                .fragment(link)
                .build()
            Page(page - 1, url = pageUrl.toString())
        }.dropLastIfBroken()
    }

    // Working image names count up (t001, t002, ...); the last page is dropped when it breaks that sequence
    private suspend fun List<Page>.dropLastIfBroken(): List<Page> {
        if (size < 2) return this

        val pageNumbers = takeLast(2).map { page ->
            if (page.imageUrl == null) page.imageUrl = getImageUrl(page)
            page.imageUrl!!.substringBeforeLast(".").substringAfterLast("/").takeLast(2).toIntOrNull()
                ?: return dropLast(1)
        }

        return if ((pageNumbers[1] - pageNumbers[0]).mod(100) == 1) this else dropLast(1)
    }

    override suspend fun getImageUrl(page: Page): String {
        val pageUrl = page.url.toHttpUrl()
        val xhrHeaders = headersBuilder().set("X-Requested-With", "XMLHttpRequest").build()
        val responseText = client.get(pageUrl, xhrHeaders, Fetch.XHR.from(pageUrl.fragment!!)).body.string()
        if (responseText.isEmpty()) error("Empty image response, try again later")

        val script = Unpacker.unpack(responseText)
        val host = imageHostRegex.find(script)!!.groupValues[1]
        val path = imagePathRegex.find(script)!!.groupValues[1]
        if (path == UNAVAILABLE_IMAGE) error(UNAVAILABLE_MESSAGE)
        return "https:$host$path"
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        TypeList(types.keys.sorted().toTypedArray()),
        ArtistFilter("Artist"),
        AuthorFilter("Author"),
        GenreList(genres()),
        RatingList(ratings),
        YearFilter("Year released"),
        CompletionList(completions),
    )

    companion object {
        private const val UNAVAILABLE_IMAGE = "images/war.jpg"
        private const val UNAVAILABLE_MESSAGE = "This chapter's images are not available on Mangahere"
        private val dateFormat = DateTimeFormatter.ofPattern("MMM dd,yyyy", Locale.ENGLISH)
        private val chapterIdRegex = Regex("""chapterid\s*=\s*(\d+)""")
        private val imageCountRegex = Regex("""imagecount\s*=\s*(\d+)""")
        private val guidKeyRegex = Regex("""guidkey\s*=([^;]+);""")
        private val keyCharRegex = Regex("""["']([^"']*)["']""")
        private val stripImageRegex = Regex("""["'](//[^"']+)["']""")
        private val imageHostRegex = Regex("""var pix="([^"]+)"""")
        private val imagePathRegex = Regex("""var pvalue=\["([^"]+)"""")
    }
}
