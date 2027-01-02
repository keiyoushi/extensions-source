package eu.kanade.tachiyomi.extension.es.doujinhentai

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.select.Elements
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class DoujinHentai : KeiSource() {
    private val chapterDateFormat = DateTimeFormatter.ofPattern("d MMM. yyyy", Locale.ENGLISH)

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun mangaFromElement(element: Element): SManga? {
        val manga = SManga.create()
        manga.setUrlWithoutDomain(element.attr("href"))
        manga.title = element.selectFirst("h3.font-bold")?.text() ?: return null
        manga.thumbnailUrl = element.selectFirst("img")?.let { img ->
            img.attr("abs:src").ifEmpty { img.attr("abs:data-src") }
        }
        return manga
    }

    private fun mangasPageFromDocument(document: Document): MangasPage {
        val mangas = document
            .select("div.group.bg-white.rounded-2xl a.block")
            .mapNotNull { mangaFromElement(it) }
        val hasNextPage = document.selectFirst("a[rel=next]") != null
        return MangasPage(mangas, hasNextPage)
    }

    // ── Popular ───────────────────────────────────────────────────────────────

    override suspend fun getPopularMangaList(page: Int): MangasPage = mangasPageFromDocument(client.get("$baseUrl/lista-manga-hentai?orderby=views&page=$page", Fetch.DOCUMENT).asJsoup())

    // ── Latest ────────────────────────────────────────────────────────────────

    override suspend fun getLatestMangaList(page: Int): MangasPage = mangasPageFromDocument(client.get("$baseUrl/lista-manga-hentai?orderby=last&page=$page", Fetch.DOCUMENT).asJsoup())

    // ── Search ────────────────────────────────────────────────────────────────
    // Text search uses /lista-manga-hentai?search=<query>, or /lista-de-{type}?search=<query>
    // when a type is selected. With text, only sort and type apply.
    //
    // Without text, route filters are mutually exclusive; the first one set wins, in this order:
    // genre > artist > author > scanlator > letter > type > tag.
    //
    // orderby is sent on every route. The site ignores it on genre, letter and tag; artist and
    // author have no alphabetical order, and on scanlator only "Más vistos" changes anything.
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()

        var genre = ""
        var artist = ""
        var author = ""
        var scanlator = ""
        var letter = ""
        var type = ""
        var tag = ""
        var orderBy = ""

        filters.forEach { filter ->
            when (filter) {
                is GenreFilter -> genre = filter.toUriPart()
                is ArtistFilter -> artist = filter.state.trim()
                is AuthorFilter -> author = filter.state.trim()
                is ScanlatorFilter -> scanlator = filter.state.trim()
                is LetterFilter -> letter = filter.toUriPart()
                is TypeFilter -> type = filter.toUriPart()
                is SortFilter -> orderBy = filter.toUriPart()
                // The site uses slugs: "#Big Breasts" → "Big-Breasts"
                is TagFilter -> tag = filter.state.trim().removePrefix("#").trim().replace(WHITESPACE_REGEX, "-")
                else -> {}
            }
        }

        when {
            query.isNotBlank() ->
                url.addPathSegment(if (type.isEmpty()) "lista-manga-hentai" else "lista-de-$type")
                    .addQueryParameter("search", query)
            genre.isNotEmpty() -> url.addPathSegments("lista-manga-hentai/category/$genre")
            artist.isNotEmpty() -> url.addPathSegments("lista-manga-hentai/artist").addPathSegment(artist)
            author.isNotEmpty() -> url.addPathSegments("lista-manga-hentai/author").addPathSegment(author)
            scanlator.isNotEmpty() -> url.addPathSegment("user").addPathSegment(scanlator)
            letter.isNotEmpty() -> url.addPathSegments("lista-manga-hentai/letra/$letter")
            type.isNotEmpty() -> url.addPathSegment("lista-de-$type")
            tag.isNotEmpty() -> url.addPathSegments("lista-manga-hentai/tag").addPathSegment(tag)
            else -> url.addPathSegment("lista-manga-hentai")
        }

        if (orderBy.isNotEmpty()) url.addQueryParameter("orderby", orderBy)
        url.addQueryParameter("page", page.toString())
        return mangasPageFromDocument(client.get(url.build(), Fetch.DOCUMENT).asJsoup())
    }

    // ── Manga details ──────────────────────────────────────────────────────────
    // Authors: <a rel="author" href=".../author/...">
    // Artists: <a href=".../artist/..."> (no rel="author")
    // A title may have only artists, only authors, or both.
    private fun mangaDetailsParse(document: Document): SManga {
        val main: Element = document.selectFirst("main#main-content") ?: document.body()
        val manga = SManga.create()

        manga.title = main.selectFirst("h1")!!.text()

        val authors = main.select("a[rel=author]").texts()
        val artists = main.select("a[href*='/artist/']").texts()

        manga.author = authors.ifEmpty { artists }.joinToString(", ").ifEmpty { null }
        manga.artist = artists.ifEmpty { authors }.joinToString(", ").ifEmpty { null }

        manga.description = main.selectFirst("div.prose")?.text()

        val categories = main.select("a[rel=tag][href*='/category/']").texts()
        val tags = main.select("a[rel=tag][href*='/tag/']").mapNotNull {
            it.text().trimStart('#').takeIf { t -> t.isNotBlank() }
        }
        manga.genres = (categories + tags).distinct()

        val statusText = main.selectFirst("span[aria-label^=Estado]")?.text()
            ?: main.selectFirst("div.absolute span")?.text() ?: ""
        manga.status = when {
            statusText.contains("Ongoing", ignoreCase = true) ||
                statusText.contains("En curso", ignoreCase = true) -> SManga.Status.ONGOING
            statusText.contains("Complet", ignoreCase = true) -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }

        manga.thumbnailUrl = main.selectFirst("figure img")?.attr("abs:src")
        manga.initialized = true
        return manga
    }

    // ── Chapter list ───────────────────────────────────────────────────────────
    // Chapter slugs don't always contain "chapter" (e.g. /roman, /bokura)
    private fun chapterListParse(document: Document): List<SChapter> = document
        .select("div.flex.items-center.gap-4.p-3.mb-2.border.rounded-lg")
        .mapNotNull { chapterFromElement(it) }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.pathSegments.firstOrNull() != "manga-hentai") {
            return null
        }

        val mangaSlug = url.encodedPathSegments.getOrNull(1) ?: return null
        val mangaUrl = "$baseUrl/manga-hentai/$mangaSlug".toHttpUrl()

        return mangaDetailsParse(client.get(mangaUrl, Fetch.DOCUMENT).asJsoup()).apply {
            setUrlWithoutDomain(mangaUrl.toString())
        }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(mangaDetailsParse(document), chapterListParse(document))
    }

    private fun chapterFromElement(element: Element): SChapter {
        val chapter = SChapter.create()

        val chapterLink = element.selectFirst("div.flex-1 > a.font-bold")
            ?: element.selectFirst("div.flex-1 a")
        chapterLink?.let { chapter.setUrlWithoutDomain(it.attr("href")) }

        val baseName = chapterLink?.text()?.removePrefix("Leer ") ?: ""
        val subTitle = element.selectFirst("div.flex-1 div.text-sm.font-medium")?.text() ?: ""
        chapter.name = if (subTitle.isNotEmpty() && subTitle != baseName) "$baseName: $subTitle" else baseName

        chapter.scanlators = listOfNotNull(element.selectFirst("div.text-sm.text-right a[href*='/user/']")?.text())

        val dateText = element.select("div.text-sm.text-right span.font-medium")
            .lastOrNull()?.text()
        if (!dateText.isNullOrEmpty()) {
            chapter.dateUpload = chapterDateFormat.tryParseDate(dateText)
        }

        return chapter
    }

    // ── Pages ──────────────────────────────────────────────────────────────────
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()

        // The HTML only renders the current page; this script variable has the full list
        val json = document.select("script")
            .firstNotNullOfOrNull { PAGE_URLS_JSON_REGEX.find(it.data()) }
            ?.groupValues?.get(1)
            ?: throw Exception(UNREADABLE_PAGES)

        // A chapter without pages prints an empty array instead of an object
        if (json == "[]") return emptyList()

        val pages = try {
            json.parseAs<Map<Int, String>>()
        } catch (e: IllegalArgumentException) {
            throw Exception(UNREADABLE_PAGES, e)
        }

        return pages.entries
            .sortedBy { it.key }
            .mapIndexed { index, (_, url) -> Page(index, imageUrl = url) }
    }

    // ── Filters Layout────────────────────────────────────────────────────────────────
    override fun getFilterList(data: JsonElement?) = FilterList(
        Filter.Header("Con texto: solo orden y tipo. Sin texto: un filtro de ruta"),
        Filter.Header("Orden en artista/autor: sin alfabético; scanlator: solo vistos"),
        Filter.Separator(),
        GenreFilter(),
        Filter.Separator(),
        TypeFilter(),
        Filter.Separator(),
        SortFilter(),
        Filter.Separator(),
        Filter.Header("Buscar por artista o autor, vale parte del nombre (ej: saigado, milftoon)"),
        ArtistFilter(),
        AuthorFilter(),
        Filter.Separator(),
        Filter.Header("Buscar por scanlator/usuario exacto (ej: NekoCreme, Fritz Translations)"),
        ScanlatorFilter(),
        Filter.Separator(),
        Filter.Header("Filtrar por primera letra del título"),
        LetterFilter(),
        Filter.Separator(),
        Filter.Header("Filtrar por etiqueta (ej: big breasts, tetonas)"),
        TagFilter(),
    )

    companion object {
        // Up to the last `;` on the line, since a URL may contain one
        private val PAGE_URLS_JSON_REGEX = Regex("""const pageUrls\s*=\s*(.+);""")
        private val WHITESPACE_REGEX = Regex("""\s+""")
        private const val UNREADABLE_PAGES = "No se pudo leer la lista de páginas; puede que la web haya cambiado"
    }
}

private fun Elements.texts(): List<String> = this.mapNotNull { it.text().takeIf { t -> t.isNotBlank() } }
