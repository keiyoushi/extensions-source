package eu.kanade.tachiyomi.extension.pt.xxxyaoi

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.array
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.io.IOException
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

@Source
abstract class XXXYaoi : KeiSource() {

    override val supportsFilterFetching = true

    override val supportsRelatedMangas = true

    override fun OkHttpClient.Builder.configureClient() = apply {
        rateLimit(3, 1.seconds)
    }

    override fun getHomeUrl() = "$baseUrl/manga/"

    override suspend fun getPopularMangaList(page: Int) = libraryPage(page)

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val document = client.get(pageUrl(page), Fetch.DOCUMENT).asJsoup()
        return parseMangaList(document)
    }

    private fun pageUrl(page: Int) = "$baseUrl/manga/${if (page > 1) "page/$page/" else ""}"

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = libraryPage(
        page = page,
        orderby = filters.firstInstance<SortFilter>().value,
        search = query.trim(),
        status = filters.firstInstance<StatusFilter>().value,
        genre = filters.firstInstanceOrNull<GenreFilter>()?.value.orEmpty(),
    )

    private suspend fun libraryPage(
        page: Int,
        orderby: String = DEFAULT_ORDER,
        search: String = "",
        status: String = "",
        genre: String = "",
    ): MangasPage {
        val url = buildLibraryUrl(page, orderby, search, status, genre)
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return parseMangaList(document)
    }

    private fun buildLibraryUrl(
        page: Int,
        orderby: String,
        search: String,
        status: String,
        genre: String,
    ): String = buildString {
        if (search.isNotEmpty()) {
            append("$baseUrl/?s=").append(search).append("&post_type=wp-manga")
            if (page > 1) append("&paged=").append(page)
        } else if (genre.isNotEmpty()) {
            append("$baseUrl/manga-genre/").append(genre).append("/")
            if (page > 1) append("page/").append(page).append("/")
        } else {
            append("$baseUrl/manga/")
            if (page > 1) append("page/").append(page).append("/")
        }
        if (orderby != DEFAULT_ORDER) {
            append(if (toString().contains("?")) "&" else "?").append("m_orderby=").append(orderby)
        }
        if (status.isNotEmpty()) {
            append(if (toString().contains("?")) "&" else "?").append("status=").append(status)
        }
    }

    private fun parseMangaList(document: Document): MangasPage {
        val mangas = document.select("a[href]").mapNotNull { link ->
            val href = link.attrOrNull("abs:href") ?: return@mapNotNull null
            val path = href.toHttpUrl().encodedPath ?: return@mapNotNull null
            if (!path.matches(SERIES_PATH)) return@mapNotNull null
            val title = link.attrOrNull("title") ?: link.textOrNull() ?: return@mapNotNull null
            val thumbnail = link.selectFirst("img")?.let { img ->
                img.attrOrNull("data-src") ?: img.attrOrNull("abs:src") ?: null
            }?.ifEmpty { null }
            SManga.create().apply {
                url = path
                this.title = title
                thumbnailUrl = thumbnail
            }
        }.distinctBy { it.url }
        val hasNextPage = document.selectFirst("a.nextpostslink") != null
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaUpdate(manga: SManga, chapters: List<SChapter>, fetchDetails: Boolean, fetchChapters: Boolean): SMangaUpdate {
        val document = seriesDocument(getMangaUrl(manga))
        return SMangaUpdate(parseDetails(document).apply { url = manga.url }, parseChapters(document))
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "manga" || url.pathSegments.size < 2) return null
        val seriesUrl = url.newBuilder().encodedPath("/").addPathSegment("manga").addPathSegment(url.pathSegments[1]).addPathSegment("").query(null).build()
        return parseDetails(seriesDocument(seriesUrl.toString())).apply { initialized = true }
    }

    private suspend fun seriesDocument(url: String) = client.get(url, Fetch.DOCUMENT).asJsoup()

    private fun parseDetails(document: Document) = SManga.create().apply {
        url = document.location().toHttpUrl().encodedPath
        title = document.selectFirst("h1.htitle")?.textOrNull()!!
        thumbnailUrl = document.selectFirst("img.wp-post-image")?.absUrl("src")?.ifEmpty { null }
        description = MarkdownDescription.Builder()
            .description(document.selectFirst("#syn"))
            .build()
        val genreText = document.select(".htag:not(.htag--status)").eachText()?.joinToString()
        genre = genreText?.takeIf { it.isNotBlank() }
    }

    private fun parseChapters(document: Document): List<SChapter> {
        val mangaPath = document.location().toHttpUrl().encodedPath
        val script = document.selectFirst("script#mk-chapters-data[type=application/json]")
        val data = script?.data()?.parseAs<JsonObject>() ?: return emptyList()
        val items = data["items"]?.array.orEmpty()
        return items.mapIndexed { index, item ->
            val obj = item as JsonObject
            val chapterUrl = obj["url"]?.stringOrNull ?: return@mapIndexed null
            val path = chapterUrl.toHttpUrl().encodedPath
            val slug = path.removePrefix(mangaPath).trimEnd('/')
            if (slug.isEmpty() || '/' in slug) return@mapIndexed null
            SChapter.create().apply {
                url = slug
                name = obj["name"]?.stringOrNull ?: return@mapIndexed null
                dateUpload = obj["ago"]?.stringOrNull?.let { DATE_FORMAT.tryParseDate(it, ZoneOffset.UTC) } ?: 0L
                memo = buildJsonObject { put("mangaPath", mangaPath) }
            }
        }.filterNotNull().distinctBy { it.url }
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val mangaPath = chapter.memo.getStringOrNull("mangaPath") ?: throw IOException("Atualize a lista de capítulos")
        return baseUrl.toHttpUrl().newBuilder().encodedPath(mangaPath).addPathSegment(chapter.url).addPathSegment("").build().toString()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val document = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()
        return document.select("img.wp-manga-chapter-img").mapNotNull { img ->
            val url = img.attrOrNull("data-src") ?: img.attrOrNull("src") ?: return@mapNotNull null
            if (url.contains("dflazy.jpg")) return@mapNotNull null
            url
        }.mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = seriesDocument(getMangaUrl(manga))
        .select("a[href]")
        .mapNotNull { link ->
            val href = link.attrOrNull("abs:href") ?: return@mapNotNull null
            val path = href.toHttpUrl().encodedPath ?: return@mapNotNull null
            if (!path.matches(SERIES_PATH) || path == manga.url) return@mapNotNull null
            val title = link.attrOrNull("title") ?: link.textOrNull() ?: return@mapNotNull null
            val thumbnail = link.selectFirst("img")?.let { img ->
                img.attrOrNull("abs:src") ?: img.attrOrNull("data-src") ?: null
            }?.ifEmpty { null }
            SManga.create().apply {
                url = path
                this.title = title
                thumbnailUrl = thumbnail
            }
        }
        .distinctBy { it.url }

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<Genre>>().orEmpty()
        return FilterList(
            buildList {
                add(SortFilter())
                add(StatusFilter())
                if (genres.isNotEmpty()) add(GenreFilter(genres))
            },
        )
    }

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/manga/", Fetch.DOCUMENT).asJsoup()
        .select("a.chip[href*=manga-genre]")
        .mapNotNull { element ->
            val slug = element.attrOrNull("abs:href")?.toHttpUrl()?.pathSegments?.lastOrNull() ?: return@mapNotNull null
            val name = element.textOrNull() ?: return@mapNotNull null
            Genre(name, slug)
        }
        .distinctBy { it.slug }
        .toJsonElement()

    private fun String?.toStatus(): SManga.Status {
        val status = this?.lowercase() ?: return SManga.Status.UNKNOWN
        return when {
            "andamento" in status || "ongoing" in status -> SManga.Status.ONGOING
            "conclu" in status -> SManga.Status.COMPLETED
            "hiatus" in status -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
    }

    companion object {
        private const val DEFAULT_ORDER = "latest"
        private val SERIES_PATH = Regex("""^/manga/[^/]+/$""")
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)
    }
}
