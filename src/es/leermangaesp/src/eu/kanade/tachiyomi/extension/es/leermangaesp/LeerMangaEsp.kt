package eu.kanade.tachiyomi.extension.es.leermangaesp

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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class LeerMangaEsp : KeiSource() {
    override val altTitlesHeading = "Títulos alternativos"

    // The site's session cookie grows with every series opened until its pages answer 502
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addCookie("sessionid" to "")

    private val chapterDateFormat = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)

    private val imageBaseUrl get() = "https://images.${baseUrl.toHttpUrl().host}/file/leermangaesp"

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val mangas = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
            .selectFirst("script#ssr-trends-data")!!
            .data()
            .parseAs<List<MangaDto>>()

        return MangasPage(mangas.map { it.toSManga(imageBaseUrl) }, hasNextPage = false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val mangas = client.get("$baseUrl/api/latest_chapters_with_dates/", Fetch.XHR).parseAs<List<MangaDto>>()
            .sortedByDescending { it.fechaPublicacion.orEmpty() }

        return MangasPage(mangas.map { it.toSManga(imageBaseUrl) }, hasNextPage = false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (url.pathSegments.firstOrNull() !in setOf("info", "lectura")) return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return null

        return parseMangaDetails(client.get("$baseUrl/info/$slug/", Fetch.DOCUMENT).asJsoup())
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genres = filters.firstInstanceOrNull<GenreFilter>()?.selected.orEmpty()
        val type = filters.firstInstanceOrNull<TypeFilter>()?.toUriPart()
        val minChapters = filters.firstInstanceOrNull<ChaptersFilter>()?.toUriPart()

        val url = "$baseUrl/api/buscar_mangas/".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("page_size", PAGE_SIZE.toString())
            .apply {
                if (query.isNotBlank()) addQueryParameter("query", query.trim())
                if (type != null) addQueryParameter("tipo", type)
                if (genres.isNotEmpty()) addQueryParameter("generos", genres.joinToString(","))
                if (minChapters != null) addQueryParameter("capitulos", minChapters)
            }
            .build()

        val dto = client.get(url, Fetch.XHR).parseAs<MangaListDto>()

        return MangasPage(
            mangas = dto.resultados.map { it.toSManga(imageBaseUrl) },
            hasNextPage = dto.page < dto.totalPages,
        )
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/info/${manga.url}/"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        var document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val details = parseMangaDetails(document)
        if (!fetchChapters) return SMangaUpdate(details, chapters)

        val chapterList = buildList {
            while (true) {
                addAll(document.parseChapterPage())
                val nextUrl = document.selectFirst("#more-link")?.absUrl("href") ?: break
                document = client.get(nextUrl, Fetch.DOCUMENT).asJsoup()
            }
        }

        return SMangaUpdate(details, chapterList)
    }

    private fun parseMangaDetails(document: Document): SManga {
        val rating = document.selectFirst("#rating-avg")?.text()?.toDoubleOrNull()

        return SManga(
            url = document.location().toHttpUrl().pathSegments[1],
            title = document.selectFirst("h1.manga-title")!!.text(),
            thumbnailUrl = document.selectFirst("img.manga-cover")?.absUrl("src"),
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("#synopsis-text"))
                .build(),
            altTitles = document.select(".alternate-titles li").map { it.text() },
            rating = SManga.Rating.of(rating?.takeIf { it > 0 }, max = 5),
            genres = listOfNotNull(
                document.body().attrOrNull("data-manga-tipo"),
                document.body().attrOrNull("data-manga-demografia"),
            ) + document.select("#info-generos .genero-item").map { it.text() },
            originalLanguage = when (document.body().attrOrNull("data-manga-tipo")?.lowercase()) {
                "manga" -> "ja"
                "manhwa" -> "ko"
                "manhua" -> "zh"
                else -> null
            },
            status = parseStatus(document.selectFirst("#info-block .status-text")?.text()),
            initialized = true,
        )
    }

    private fun parseStatus(status: String?): SManga.Status {
        val normalized = status?.lowercase(Locale.ROOT) ?: return SManga.Status.UNKNOWN
        return when {
            "en curso" in normalized -> SManga.Status.ONGOING
            "finalizado" in normalized || "completo" in normalized -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
    }

    private fun Document.parseChapterPage(): List<SChapter> = select("#chapter-list a.chapter-link[data-chapter]").map { element ->
        SChapter(
            url = element.absUrl("href").toHttpUrl().encodedPath,
            name = element.selectFirst(".chapter-title")!!.text(),
            chapterNumber = element.attr("data-chapter").toFloatOrNull() ?: -1f,
            dateUpload = chapterDateFormat.tryParseDate(element.selectFirst(".chapter-date")?.textOrNull()),
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select("#cascade-view img.manga-image").mapIndexed { index, img ->
            Page(index, imageUrl = img.absUrl("src"))
        }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/biblioteca/", Fetch.DOCUMENT).asJsoup()
        .select("button[data-genero]")
        .map { it.attr("data-genero") }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<String>>().orEmpty()
        return FilterList(
            listOfNotNull(
                TypeFilter(),
                ChaptersFilter(),
                genres.takeIf { it.isNotEmpty() }?.let(::GenreFilter),
            ),
        )
    }

    companion object {
        private const val PAGE_SIZE = 20
    }
}
