package eu.kanade.tachiyomi.extension.es.jeazscans

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.util.Calendar
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

@Source
abstract class JeazScans : KeiSource() {
    override fun OkHttpClient.Builder.configureClient() = this
        .rateLimit(25, 40.seconds) { it.encodedPath == "/api_capitulos_manga.php" }
        .rateLimit(20, 100.seconds) { it.pathSegments.first() == "leer" }

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", FilterList(SortFilter(SortFilter.POPULAR)))

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", FilterList(SortFilter(SortFilter.LATEST)))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/directorio.php".toHttpUrl().newBuilder().apply {
            if (query.isNotEmpty()) addQueryParameter("q", query)
            filters.firstInstanceOrNull<TypeFilter>()?.value?.let { addQueryParameter("tipo", it) }
            filters.firstInstanceOrNull<StatusFilter>()?.value?.let { addQueryParameter("estado", it) }
            filters.firstInstanceOrNull<GenreFilter>()?.state?.filter { it.state }?.forEach {
                addQueryParameter("generos[]", it.name)
            }
            filters.firstInstanceOrNull<SortFilter>()?.value?.let { addQueryParameter("orden", it) }
            addQueryParameter("page", page.toString())
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("a.directory-card")
            .filterNot { it.selectFirst(".directory-type")?.text() == "novela" }
            .map { it.toSManga() }
        val hasNextPage = document.selectFirst("a[aria-label='Página siguiente']") != null

        return MangasPage(mangas, hasNextPage)
    }

    private fun Element.toSManga() = SManga(
        url = mangaPath(absUrl("href").toHttpUrl().queryParameter("id")!!),
        title = selectFirst("h3")!!.text(),
        thumbnailUrl = selectFirst("img")?.absUrl("src"),
    )

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        val pageUrl = when {
            segments.first() == "manga.php" -> url.queryParameter("id")?.let { baseUrl + mangaPath(it) }
            (segments.first() == "manga" || segments.first() == "leer") && segments.size >= 2 -> "$baseUrl/manga/${segments[1]}"
            else -> null
        } ?: return null

        val document = client.get(pageUrl, Fetch.DOCUMENT).asJsoup()
        return mangaDetailsParse(document, mangaPath(document.mangaId())).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        return SMangaUpdate(
            manga = { mangaDetailsParse(document, manga.url) },
            chapters = { chapterList(document) },
        )
    }

    private fun mangaDetailsParse(document: Document, url: String): SManga {
        val statusText = document.selectFirst("span.status-badge")?.text()?.lowercase()
        return SManga(
            url = url,
            title = document.selectFirst("h1.blood-title")!!.text(),
            thumbnailUrl = document.selectFirst("div.cultivation-panel img")?.absUrl("src"),
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("#mangaSynopsis")?.ownText())
                .build(),
            genres = document.select("a[href*='directorio.php?genero=']").map { it.text() },
            status = when (statusText) {
                "en emisión" -> SManga.Status.ONGOING
                "finalizado" -> SManga.Status.COMPLETED
                "pausado", "hiatus" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
        )
    }

    private fun Document.mangaId() = selectFirst("[data-manga-id]")!!.attr("data-manga-id")

    // The manga page only renders the first chapters, the rest are loaded from this endpoint
    private suspend fun chapterList(document: Document): List<SChapter> {
        val mangaId = document.mangaId()
        val slug = document.location().toHttpUrl().pathSegments.last()

        val chapters = mutableListOf<SChapter>()
        var offset = 0
        do {
            val apiUrl = "$baseUrl/api_capitulos_manga.php".toHttpUrl().newBuilder()
                .addQueryParameter("manga_id", mangaId)
                .addQueryParameter("offset", offset.toString())
                .addQueryParameter("limit", CHAPTERS_PER_REQUEST.toString())
                .addQueryParameter("orden", "desc")
                .build()
            val result = client.get(apiUrl, Fetch.XHR.from(document.location())).parseAs<ChaptersResponse>()

            result.chapters.filterNot { it.isLocked }.mapTo(chapters) { chapter ->
                SChapter(
                    // Number format of the chapter links the site rendered before; the site redirects it
                    url = "/leer/$slug/capitulo-${chapter.number.toBigDecimal().setScale(2)}",
                    name = chapter.title.ifEmpty { "Capítulo ${chapter.number}" },
                    number = chapter.number.toDouble(),
                    dateUpload = parseChapterDate(chapter.publishedAt),
                )
            }

            offset += result.chapters.size
        } while (result.hasMore && result.chapters.isNotEmpty())

        return chapters
    }

    private fun parseChapterDate(date: String?): Long {
        val lowercaseDate = date?.lowercase() ?: return 0L
        if (lowercaseDate == "hoy") return Clock.System.now().toEpochMilliseconds()
        if (lowercaseDate == "ayer") return Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -1) }.timeInMillis
        if (!lowercaseDate.contains("hace")) return 0L
        val number = NUMBER_REGEX.find(lowercaseDate)?.value?.toIntOrNull() ?: 1
        val field = when {
            lowercaseDate.contains("segundo") -> Calendar.SECOND
            lowercaseDate.contains("minuto") -> Calendar.MINUTE
            lowercaseDate.contains("hora") -> Calendar.HOUR
            lowercaseDate.contains("día") || lowercaseDate.contains("dia") -> Calendar.DAY_OF_MONTH
            lowercaseDate.contains("semana") -> Calendar.WEEK_OF_YEAR
            lowercaseDate.contains("mes") -> Calendar.MONTH
            lowercaseDate.contains("año") -> Calendar.YEAR
            else -> return 0L
        }
        return Calendar.getInstance().apply { add(field, -number) }.timeInMillis
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val imageUrls = document.select("img.reader-page-image").map { if (it.attr("data-src").isEmpty()) "" else it.absUrl("data-src") }.toMutableList()

        // The reader fills the empty data-src of the pages after the first from the ticket response
        document.select("script").firstNotNullOfOrNull { READER_TICKET_REGEX.find(it.data()) }
            ?.groupValues?.get(1)?.parseAs<ReaderTicket>()
            ?.let { ticket ->
                val body = TicketRequest(ticket.chapter, ticket.nonce, solveProofOfWork(ticket.nonce, ticket.bits)).toJsonRequestBody()
                client.post(ticket.url.resolveUrl(document), Fetch.XHR.from(document.location()), body).parseAs<TicketResponse>()
                    .pages.forEach { imageUrls[it.index] = it.url.resolveUrl(document) }
            }

        return imageUrls.mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl) }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/directorio.php", Fetch.DOCUMENT).asJsoup()
        .select("input[name='generos[]']")
        .map { it.attr("value") }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<String>>().orEmpty()
        return FilterList(
            buildList {
                add(SortFilter(SortFilter.POPULAR))
                add(TypeFilter())
                add(StatusFilter())
                if (genres.isNotEmpty()) add(GenreFilter(genres))
            },
        )
    }

    private fun String.resolveUrl(document: Document) = document.location().toHttpUrl().resolve(this)!!.toString()

    // Smallest counter whose SHA-256("nonce:counter") starts with `bits` zero bits
    private fun solveProofOfWork(nonce: String, bits: Int): String = generateSequence(0L) { it + 1 }
        .first { "$nonce:$it".sha256().leadingZeroBits() >= bits }
        .toString()

    private fun ByteArray.leadingZeroBits(): Int {
        val firstNonZero = indexOfFirst { it.toInt() != 0 }
        if (firstNonZero == -1) return size * 8
        return firstNonZero * 8 + Integer.numberOfLeadingZeros(this[firstNonZero].toInt() and 0xff) - 24
    }

    private fun mangaPath(id: String) = "/manga.php?id=$id"

    companion object {
        private const val CHAPTERS_PER_REQUEST = 30
        private val NUMBER_REGEX = Regex("""\d+""")
        private val READER_TICKET_REGEX = Regex("""readerTicket:\s*(\{[^\}]*\})""")
    }
}
