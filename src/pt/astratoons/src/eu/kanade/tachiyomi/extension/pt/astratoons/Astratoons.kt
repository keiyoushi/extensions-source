package eu.kanade.tachiyomi.extension.pt.astratoons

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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class Astratoons : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = rateLimit(2)

    override suspend fun getPopularMangaList(page: Int) = getLibraryPage(page, "", FilterList(SortFilter("vistas")))

    override suspend fun getLatestMangaList(page: Int) = getLibraryPage(page, "", FilterList(SortFilter("atualizadas")))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getLibraryPage(page, query, filters)

    private suspend fun getLibraryPage(page: Int, query: String, filters: FilterList): MangasPage {
        val listUrl = "$baseUrl/manga/todos/".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())

        if (query.isNotEmpty()) {
            listUrl.addQueryParameter("q", query)
        }

        filters.firstInstanceOrNull<SortFilter>()?.let { listUrl.addQueryParameter("ordem", it.toQuery()) }
        filters.firstInstanceOrNull<TypeFilter>()?.toQuery()
            ?.let { listUrl.addQueryParameter("tipo", it) }
        filters.firstInstanceOrNull<StatusFilter>()?.state
            ?.filter { it.state }
            ?.forEach { listUrl.addQueryParameter("status", it.value) }
        filters.firstInstanceOrNull<GenreFilter>()?.state
            ?.filter { it.state }
            ?.forEach { listUrl.addQueryParameter("genero", it.value) }

        val document = client.get(listUrl.build(), Fetch.DOCUMENT).asJsoup()

        val mangas = document.select("article:has(> h2 a)").map { element ->
            val link = element.selectFirst("h2 a")!!
            SManga(
                url = slugOf(link.absUrl("href").toHttpUrl()),
                title = link.text(),
                thumbnailUrl = element.selectFirst("img")?.absUrl("src"),
            )
        }
        return MangasPage(mangas, document.hasNextPage())
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val manga = SManga(url = slugOf(url), title = "")
        return parseDetails(manga, client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup())
            .apply { initialized = true }
    }

    // Before the site's rewrite manga urls were "/comics/<slug>", and a library entry keeps its url,
    // so the slug is always the last segment.
    override fun getMangaUrl(manga: SManga) = "$baseUrl/${manga.url.trim('/').substringAfterLast('/')}/"

    override suspend fun getMangaUpdate(manga: SManga, chapters: List<SChapter>, fetchDetails: Boolean, fetchChapters: Boolean): SMangaUpdate {
        val mangaUrl = getMangaUrl(manga)
        var document = client.get(mangaUrl, Fetch.DOCUMENT).asJsoup()
        parseDetails(manga, document)

        val chapterList = mutableListOf<SChapter>()
        var page = 1
        while (true) {
            chapterList += document.select("a[data-link-cap]").map { element ->
                SChapter(
                    url = element.absUrl("href").toHttpUrl().encodedPath,
                    name = element.selectFirst("p.font-semibold span.truncate")!!.text(),
                    dateUpload = DATE_FORMAT.tryParseDate(element.selectFirst("span:has(i.fa-clock)")?.text()),
                )
            }
            if (!document.hasNextPage()) break
            document = client.get("$mangaUrl?page=${++page}", Fetch.DOCUMENT).asJsoup()
        }

        return SMangaUpdate(manga, chapterList)
    }

    private fun parseDetails(manga: SManga, document: Document) = manga.apply {
        title = document.selectFirst("h1")!!.text()
        thumbnailUrl = document.selectFirst("img[alt$=Capa]")?.absUrl("src")
        description = document.selectFirst("[data-sinopse-texto]")?.let { synopsis ->
            // The only div is the fade-out overlay over the collapsed text
            synopsis.select("> div").remove()
            MarkdownDescription.Builder().description(synopsis).build()
        }
        genre = document.select("h1 ~ div a[href*='genero=']").joinToString { it.text() }
        val labels = document.select("div:has(+ h1) span.etiqueta").map { it.text().lowercase() }
        status = when {
            "em andamento" in labels || "em dia" in labels -> SManga.Status.ONGOING
            "completo" in labels -> SManga.Status.COMPLETED
            "hiato" in labels -> SManga.Status.ON_HIATUS
            "cancelado" in labels -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select("#leitor [data-paginas] img").mapIndexed { index, element ->
            Page(index, imageUrl = element.absUrl("src"))
        }
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        SortFilter("vistas"),
        TypeFilter(),
        StatusFilter(),
        GenreFilter(),
    )

    // A series lives at "/<slug>/", its chapters at "/manga/<slug>/capitulo/<n>/".
    private fun slugOf(url: HttpUrl): String {
        val segments = url.pathSegments.filter(String::isNotEmpty)
        return if (segments.first() == "manga") segments[1] else segments.first()
    }

    private fun Document.hasNextPage() = selectFirst("nav[aria-label=Paginação] a[aria-label=Próxima]") != null

    companion object {
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)
    }
}
