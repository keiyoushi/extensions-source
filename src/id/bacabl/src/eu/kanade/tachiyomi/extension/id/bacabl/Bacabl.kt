package eu.kanade.tachiyomi.extension.id.bacabl

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Source
abstract class Bacabl : KeiSource() {

    override suspend fun getPopularManga(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("hot")
            addQueryParameter("page", page.toString())
        }.build()
        return mangaListPage(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    override suspend fun getLatestUpdates(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
        }.build()
        return mangaListPage(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegments("search/manga")
            if (query.isNotBlank()) {
                addQueryParameter("keyword", query)
            }
            filters.firstInstanceOrNull<GenreFilter>()?.toUriPart()?.takeIf(String::isNotEmpty)?.let {
                addQueryParameter("genre", it)
            }
            filters.firstInstanceOrNull<TagFilter>()?.toUriPart()?.takeIf(String::isNotEmpty)?.let {
                addQueryParameter("tag", it)
            }
            filters.firstInstanceOrNull<YearFilter>()?.toUriPart()?.takeIf(String::isNotEmpty)?.let {
                addQueryParameter("year", it)
            }
            addQueryParameter("page", page.toString())
        }.build()
        return mangaListPage(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    override fun getMangaUrl(manga: SManga): String = if (manga.url.startsWith("/")) "$baseUrl${manga.url}" else "$baseUrl/manga/${manga.url}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? = runCatching {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (url.pathSegments.firstOrNull() != "manga") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return null

        val manga = SManga.create().apply { this.url = slug }
        getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga.apply {
            initialized = true
        }
    }.getOrNull()

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val details = parseMangaDetails(document)
        val (parsedChapters, lastUpdated) = parseChapterList(document)
        return SMangaUpdate(
            manga = SManga.create().apply {
                url = manga.url
                title = details.title.ifEmpty { manga.title }
                thumbnail_url = details.thumbnailUrl
                description = details.description
                genre = details.genre
                status = details.status
                initialized = true
            },
            chapters = parsedChapters.mapIndexed { index, chapter ->
                SChapter.create().apply {
                    name = chapter.name
                    url = chapter.url
                    chapter_number = chapter.number
                    if (index == 0 && lastUpdated != 0L) {
                        date_upload = lastUpdated
                    }
                }
            },
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return parsePageList(document)
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        GenreFilter(),
        TagFilter(),
        YearFilter(),
    )

    private fun mangaListPage(document: Document): MangasPage {
        val (items, hasNextPage) = parseMangaList(document)
        val mangas = items.map { item ->
            SManga.create().apply {
                url = item.slug
                title = item.title
                thumbnail_url = item.thumbnailUrl
            }
        }
        return MangasPage(mangas, hasNextPage)
    }
}

internal class MangaListItem(val slug: String, val title: String, val thumbnailUrl: String?)

internal class MangaDetailsData(
    val title: String,
    val thumbnailUrl: String?,
    val description: String?,
    val genre: String?,
    val status: Int,
)

internal class ChapterItem(val name: String, val url: String, val number: Float)

private val dateTimeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
private val chapterNumberRegex = Regex("""\d+(?:\.\d+)?""")

internal fun parseMangaList(document: Document): Pair<List<MangaListItem>, Boolean> {
    val covers = mutableMapOf<String, String>()
    document.select("a[href*=/manga/]").forEach { anchor ->
        val slug = mangaSlugFromHref(anchor) ?: return@forEach
        val image = anchor.selectFirst("img[data-original]") ?: return@forEach
        covers.putIfAbsent(slug, image.absUrl("data-original"))
    }

    val mangas = document.select("a[href*=/manga/]").mapNotNull { anchor ->
        val slug = mangaSlugFromHref(anchor) ?: return@mapNotNull null
        val title = anchor.selectFirst("h3")?.text().orEmpty()
        if (title.isEmpty()) return@mapNotNull null
        MangaListItem(slug, title, covers[slug])
    }.distinctBy(MangaListItem::slug)

    // The site only renders the next-page arrow on pages that are not the last one.
    val hasNextPage = mangas.isNotEmpty() &&
        document.selectFirst("div[role=navigation]")?.select("a")?.any { it.text() == "›" } == true
    return mangas to hasNextPage
}

internal fun parseMangaDetails(document: Document): MangaDetailsData {
    val genre = buildList {
        tableRowValue(document, "Genre")?.select("a")?.forEach { add(it.text()) }
        tableRowValue(document, "Tags")?.select("a")?.forEach { add(it.text()) }
    }.joinToString().ifEmpty { null }
    return MangaDetailsData(
        title = document.selectFirst("h1")?.text().orEmpty(),
        thumbnailUrl = document.selectFirst("meta[property=og:image]")?.attrOrNull("content")
            ?: document.selectFirst("img[src*=/covers/]")?.absUrl("src"),
        description = document.selectFirst("div.work-break")?.text(),
        genre = genre,
        status = when (tableRowValue(document, "Status")?.text()?.lowercase()) {
            "completed" -> SManga.COMPLETED
            "ongoing" -> SManga.ONGOING
            else -> SManga.UNKNOWN
        },
    )
}

internal fun parseChapterList(document: Document): Pair<List<ChapterItem>, Long> {
    val chapters = document.selectFirst("#chapter")?.select("a[href*=/chapter-]")?.mapNotNull { anchor ->
        val spans = anchor.select("span")
        val nameSpan = spans.firstOrNull { it.text().startsWith("Chapter", ignoreCase = true) }
            ?: spans.firstOrNull { chapterNumberRegex.containsMatchIn(it.text()) }
            ?: return@mapNotNull null
        val href = anchor.absUrl("href").takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val team = anchor.selectFirst("em")?.text()
        ChapterItem(
            name = listOfNotNull(team?.takeIf(String::isNotEmpty), nameSpan.text()).joinToString(" "),
            url = href.toHttpUrlOrNull()?.encodedPath ?: href,
            number = chapterNumberRegex.find(nameSpan.text())?.value?.toFloatOrNull() ?: -1f,
        )
    }.orEmpty()

    // Chapter rows only carry a relative age; the details table has the latest chapter's date.
    val lastUpdated = tableRowValue(document, "Terakhir Diperbarui")?.text()?.let {
        dateTimeFormat.tryParseDateTime(it, ZoneId.of("Asia/Jakarta"))
    } ?: 0L
    return chapters to lastUpdated
}

internal fun parsePageList(document: Document): List<Page> {
    val images = document.select("img[data-cdn]").ifEmpty {
        document.select("img[data-original]").filterNot { it.attr("data-original").contains("/covers/") }
    }
    return images.mapIndexed { index, image ->
        val imageUrl = image.absUrl("data-cdn").ifEmpty { image.absUrl("data-original") }
        Page(index, imageUrl = imageUrl)
    }
}

private fun mangaSlugFromHref(anchor: Element): String? {
    val url = anchor.absUrl("href").takeIf(String::isNotEmpty)?.toHttpUrlOrNull() ?: return null
    val segments = url.pathSegments
    if (segments.size != 2 || segments.firstOrNull() != "manga") return null
    return segments[1].takeIf(String::isNotEmpty)
}

private fun tableRowValue(document: Document, label: String): Element? = document.select("table tr").firstOrNull { row ->
    row.select("td").firstOrNull()?.text() == label
}?.select("td")?.lastOrNull()
