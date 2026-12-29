package eu.kanade.tachiyomi.multisrc.hwalumi

import eu.kanade.tachiyomi.source.model.FilterList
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
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

abstract class Hwalumi : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = allSeries("popular", page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = allSeries("latest", page)

    private suspend fun allSeries(sort: String, page: Int): MangasPage {
        val url = "$baseUrl/all-series".toHttpUrl().newBuilder()
            .addQueryParameter("sort", sort)
            .addQueryParameter("lang", "id")
            .addQueryParameter("page", page.toString())
            .build()
        return parseMangaList(client.get(url, Fetch.DOCUMENT).asJsoup(), page)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sortFilter = filters.firstInstanceOrNull<SortFilter>()?.getValue() ?: "latest"
        val statusFilter = filters.firstInstanceOrNull<StatusFilter>()?.getValue().orEmpty()
        val typeFilter = filters.firstInstanceOrNull<TypeFilter>()?.getValue().orEmpty()
        val genreFilter = filters.firstInstanceOrNull<GenreListFilter>()?.getIncluded().orEmpty()

        val url = "$baseUrl/browse".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) addQueryParameter("q", query)
            addQueryParameter("sort", sortFilter)
            if (statusFilter.isNotEmpty()) addQueryParameter("status", statusFilter)
            if (typeFilter.isNotEmpty()) addQueryParameter("type", typeFilter)
            if (genreFilter.isNotEmpty()) addQueryParameter("genre", genreFilter)
            addQueryParameter("lang", "id")
            addQueryParameter("page", page.toString())
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return parseMangaList(document, page)
    }

    private fun parseMangaList(document: Document, page: Int): MangasPage {
        // skip the hidden honeypot entry the site injects into every listing
        val mangas = document.select("a[href^=\"/comic/\"]:has(img:not([src*=\"flagcdn\"])):not([aria-hidden=true] a)").mapNotNull { element ->
            val img = element.selectFirst("img") ?: return@mapNotNull null
            val title = img.attrOrNull("alt") ?: element.textOrNull() ?: return@mapNotNull null

            SManga(
                url = mangaSlug(element.attr("abs:href")),
                title = title,
                thumbnailUrl = img.attrOrNull("abs:src"),
            )
        }.distinctBy { it.url }

        val hasNextPage = document.select("a[href*=\"page=${page + 1}\"]").isNotEmpty()
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() !in listOf("comic", "komik")) return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        return getMangaUpdate(
            SManga(url = slug, title = slug),
            emptyList(),
            fetchDetails = true,
            fetchChapters = true,
        ).manga().apply { initialized = true }
    }

    private fun mangaSlug(url: String): String = (if (url.startsWith("http")) url else "$baseUrl/${url.trimStart('/')}").toHttpUrl().pathSegments.last { it.isNotEmpty() }

    private fun mangaUrl(url: String): String = "$baseUrl/comic/${mangaSlug(url)}"

    override fun getMangaUrl(manga: SManga): String = mangaUrl(manga.url)

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseMangaDetails(manga, document), parseChapterList(document))
    }

    private fun parseMangaDetails(manga: SManga, document: Document): SManga = SManga(
        url = manga.url,
        title = document.selectFirst("h1")?.textOrNull() ?: manga.title,
        thumbnailUrl = document.selectFirst("aside img[src*=\"/cover\"]")?.attr("abs:src") ?: manga.thumbnailUrl,
        author = sidebarField(document, "Author"),
        artist = sidebarField(document, "Artist"),
        status = when (document.selectFirst("div:has(> div:containsOwn(Status)) > div:last-child")?.text()?.lowercase()) {
            "completed", "tamat" -> SManga.Status.COMPLETED
            "ongoing", "berjalan" -> SManga.Status.ONGOING
            "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        description = MarkdownDescription.Builder()
            .description(
                document.selectFirst("div[data-sr]")?.attrOrNull("data-sr")?.let(::decodeBase64)
                    ?: document.selectFirst("p.text-sm")?.text(),
            )
            .build(),
        extraInfo = listOf(SManga.ExtraInfo("Tahun", sidebarField(document, "Tahun"))),
        genres = document.select("a[href*=\"genre=\"]")
            .mapNotNull { it.textOrNull() }
            .distinct(),
    )

    private fun sidebarField(document: Document, label: String): String? = document.selectFirst("div:has(> span:containsOwn($label)) > span:last-child")
        ?.textOrNull()
        ?.takeUnless { it.equals("Updating", true) }

    private fun parseChapterList(document: Document): List<SChapter> = document.select("a[href*=\"/read/\"][data-chapter]").map { element ->
        SChapter(
            url = element.absUrl("href").toHttpUrl().encodedPath,
            name = element.selectFirst("> div")!!.text(),
            // The view count span carries a title, the date span doesn't
            dateUpload = parseRelativeDate(element.selectFirst("span.tabular-nums:not([title])")?.text()),
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = documentImages(client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup())

    private fun documentImages(document: Document): List<Page> = document.select("img[alt^=\"Page \"]")
        .map { it.attr("abs:src") }
        .filter { it.isNotBlank() && !it.contains("/api/image/p/") }
        .mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl) }

    private fun decodeBase64(encoded: String): String? = try {
        Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(encoded)
            .decodeToString()
            .trim()
            .takeIf { it.isNotBlank() }
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun parseRelativeDate(dateStr: String?): Long {
        if (dateStr.isNullOrBlank()) return 0L
        val text = dateStr.lowercase()
        val number = NUMBER_REGEX.find(text)?.value?.toLongOrNull() ?: return 0L
        val ago = when {
            "detik" in text -> number.seconds
            "menit" in text -> number.minutes
            "jam" in text -> number.hours
            "hari" in text -> number.days
            "minggu" in text -> (number * 7).days
            "bulan" in text -> (number * 30).days
            "tahun" in text -> (number * 365).days
            else -> return 0L
        }
        return (Clock.System.now() - ago).toEpochMilliseconds()
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/browse", Fetch.DOCUMENT).asJsoup()
        val genres = document.select("label[data-bf-genre-name] input.bf-genre-cb[value]").mapNotNull { input ->
            val value = input.attrOrNull("value") ?: return@mapNotNull null
            val name = input.parent()?.selectFirst("span.truncate")?.textOrNull() ?: return@mapNotNull null
            mapOf("name" to name, "value" to value)
        }.distinctBy { it["value"] }
        if (genres.isEmpty()) throw Exception("Failed to fetch genres")
        return mapOf("genres" to genres).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<Map<String, List<Map<String, String>>>>()?.get("genres")?.mapNotNull { map ->
            val name = map["name"]
            val value = map["value"]
            if (name != null && value != null) Genre(name, value) else null
        }

        return FilterList(
            SortFilter(),
            StatusFilter(),
            TypeFilter(),
            *listOfNotNull(genres?.takeIf { it.isNotEmpty() }?.let(::GenreListFilter)).toTypedArray(),
        )
    }

    companion object {
        private val NUMBER_REGEX = Regex("""\d+""")
    }
}
