package eu.kanade.tachiyomi.extension.en.vyvymanga

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.addCookie
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.md5
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Source
abstract class VyvyManga : KeiSource() {
    // The layout the parsers read, also when the user picked the classic one in WebView
    override fun OkHttpClient.Builder.configureClient() = addCookie("design" to "v2")

    private val dateFormat = DateTimeFormatter.ofPattern("MMM dd, yyyy", Locale.US)
    private val relativeDateRegex = Regex("""(\d+)""")
    private val ratingRegex = Regex("""([\d.]+)/10 \(([\d,]+) votes\)""")

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = "$baseUrl/search".toHttpUrl().newBuilder().apply {
            if (page != 1) addQueryParameter("page", page.toString())
        }.build()
        return parseMangasPage(client.get(url, Fetch.DOCUMENT))
    }

    private fun parseMangasPage(response: Response): MangasPage {
        val document = response.asJsoup()
        val mangas = document.select(".book-list .comic-card > a").map { element ->
            val cover = element.selectFirst("img.v2-cover")
            SManga(
                url = "/manga/${element.absUrl("href").toHttpUrl().pathSegments[1]}",
                title = element.selectFirst("h3")!!.text(),
                // The first covers load eagerly, the rest through lozad
                thumbnailUrl = cover?.absUrl(if (cover.hasAttr("data-src")) "data-src" else "src"),
            )
        }
        val hasNextPage = document.selectFirst("[rel=next]") != null
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = "$baseUrl/search".toHttpUrl().newBuilder().apply {
            addQueryParameter("sort", "updated_at")
            if (page != 1) addQueryParameter("page", page.toString())
        }.build()
        return parseMangasPage(client.get(url, Fetch.DOCUMENT))
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("page", page.toString())

        filters.forEach { filter ->
            when (filter) {
                is SearchType -> url.addQueryParameter("search_po", filter.selected)
                is SearchDescription -> if (filter.state) url.addQueryParameter("check_search_desc", "1")
                is HasChapterFilter -> url.addQueryParameter("has_chapter", if (filter.state) "1" else "0")
                is AuthorSearchType -> url.addQueryParameter("author_po", filter.selected)
                is AuthorFilter -> url.addQueryParameter("author", filter.state)
                is StatusFilter -> url.addQueryParameter("completed", filter.selected)
                is SortFilter -> url.addQueryParameter("sort", filter.selected)
                is SortType -> url.addQueryParameter("sort_type", filter.selected)
                is GenreFilter -> {
                    filter.state.forEach {
                        if (!it.isIgnored()) url.addQueryParameter(if (it.isIncluded()) "genre[]" else "exclude_genre[]", it.id)
                    }
                }
                else -> {}
            }
        }

        return parseMangasPage(client.get(url.build(), Fetch.DOCUMENT))
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        // Mirrors differ only in their top-level domain
        if (url.host.removePrefix("www.").substringBeforeLast('.') != baseUrl.toHttpUrl().host.substringBeforeLast('.')) return null
        if (url.pathSegments.size < 2 || url.pathSegments[0] != "manga") return null

        val mangaUrl = "/manga/${url.pathSegments[1]}"
        return parseManga(mangaUrl, client.get("$baseUrl$mangaUrl", Fetch.DOCUMENT).asJsoup())
            .apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val mangaUrl = manga.url
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        // Stored chapters by name: links expire and recent rows show relative dates
        val storedChapters = chapters.associateBy { it.name }
        val updatedChapters = document.select(".list-group > a").map { element ->
            val name = element.chapterName()
            val dateText = element.selectFirst(".v2-ch-date")?.text()
            val chapterDate = parseChapterDate(dateText)
            val stored = storedChapters[name]
            SChapter(
                url = stored?.url ?: "$chapterDate:$name".md5().toHexString().takeLast(10),
                name = name,
                number = element.id().removePrefix("chapter-").toDoubleOrNull() ?: Double.NaN,
                scanlators = listOfNotNull(element.attrOrNull("title")?.removePrefix("Uploaded by ")),
                dateUpload = if (stored != null && dateText?.endsWith("ago") == true) stored.dateUpload else chapterDate,
                memo = buildJsonObject {
                    put("mangaUrl", mangaUrl)
                    put("chapterUrl", element.absUrl("href"))
                },
            )
        }

        return SMangaUpdate(parseManga(mangaUrl, document), updatedChapters)
    }

    private fun parseManga(url: String, document: Document): SManga {
        val title = document.selectFirst("h1")!!.text()
        val stats = document.select(".v2-hero-head > div:has(.fa-star) > span")
        val rating = document.selectFirst(".v2-hero-head span:has(> .fa-star)")?.text()
            ?.let { ratingRegex.find(it) }
            ?.takeIf { it.groupValues[2] != "0" }

        return SManga(
            url = url,
            title = title,
            thumbnailUrl = document.selectFirst("img.manga-cover-main")?.absUrl("src"),
            artist = document.select("dt:contains(Artist) + dd a").eachText().joinToString().ifEmpty { null },
            author = document.select("dt:contains(Author) + dd a").eachText().joinToString().ifEmpty { null },
            status = stats.firstNotNullOfOrNull {
                when (it.text()) {
                    "Ongoing" -> SManga.Status.ONGOING
                    "Completed" -> SManga.Status.COMPLETED
                    else -> null
                }
            } ?: SManga.Status.UNKNOWN,
            description = MarkdownDescription.Builder()
                .description(document.selectFirst(".summary > .content")?.wholeText())
                .build(),
            rating = SManga.Rating.of(rating?.groupValues?.get(1)?.toDoubleOrNull(), max = 10, votes = rating?.groupValues?.get(2)?.replace(",", "")?.toIntOrNull()),
            altTitles = document.selectFirst("h1.title + p")?.text()?.split(',', ';').orEmpty().filter { it.trim() != title },
            genres = document.select("dt:contains(Genres) + dd a").eachText(),
        )
    }

    // Volume and chapter, as the site's classic design writes them
    private fun Element.chapterName() = listOfNotNull(selectFirst(".v2-ch-vol")?.text(), selectFirst(".v2-ch-name")!!.text()).joinToString(" ")

    override fun getChapterUrl(chapter: SChapter): String = chapter.memo["chapterUrl"]?.string
        ?: baseUrl.toHttpUrl().resolve(chapter.url)!!.toString()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val mangaUrl = chapter.memo["mangaUrl"]?.string ?: error("Refresh to reload chapters")

        // Chapter links expire after a few hours
        val url = client.get("$baseUrl$mangaUrl", Fetch.DOCUMENT).asJsoup()
            .select(".list-group > a")
            .firstOrNull { it.chapterName() == chapter.name }
            ?.absUrl("href")
            ?: error("Refresh to reload chapters")

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return document.select("img.d-block").mapIndexed { index, element ->
            Page(index, imageUrl = element.absUrl("data-src"))
        }
    }

    private fun parseChapterDate(date: String?): Long {
        date ?: return 0L

        return when {
            date.endsWith("ago") -> parseRelativeDate(date)
            else -> dateFormat.tryParseDate(date, ZoneOffset.UTC)
        }
    }

    private fun parseRelativeDate(date: String): Long {
        val number = relativeDateRegex.find(date)?.value?.toIntOrNull() ?: return 0L
        val cal = Clock.System.now()

        return when {
            date.contains("day") -> cal.minus(number.days).toEpochMilliseconds()
            date.contains("hour") -> cal.minus(number.hours).toEpochMilliseconds()
            date.contains("minute") -> cal.minus(number.minutes).toEpochMilliseconds()
            date.contains("second") -> cal.minus(number.seconds).toEpochMilliseconds()
            else -> 0L
        }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/search", Fetch.DOCUMENT).asJsoup()

        return document.select(".checkbox-genre[data-value]").map {
            GenreData(it.text(), it.attr("data-value"))
        }.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<GenreData>>()?.map { it.toGenre() }.orEmpty()

        val filterList = buildList {
            add(SearchType())
            add(SearchDescription())
            add(HasChapterFilter())
            add(AuthorSearchType())
            add(AuthorFilter())
            add(StatusFilter())
            add(SortFilter())
            add(SortType())
            if (genres.isNotEmpty()) {
                add(GenreFilter(genres))
            }
        }

        return FilterList(filterList)
    }
}
