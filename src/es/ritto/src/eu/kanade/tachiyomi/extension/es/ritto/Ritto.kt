package eu.kanade.tachiyomi.extension.es.ritto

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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Response
import org.jsoup.nodes.Document

@Source
abstract class Ritto : KeiSource() {

    override suspend fun getPopularMangaList(page: Int) = getCatalog(page) { addQueryParameter("orden", "vistas") }

    override suspend fun getLatestMangaList(page: Int) = getCatalog(page) { addQueryParameter("orden", "reciente") }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getCatalog(page) {
        if (query.isNotBlank()) addQueryParameter("busqueda", query.trim())
        filters.filterIsInstance<UrlFilter>().forEach { it.addToUrl(this) }
    }

    private suspend fun getCatalog(page: Int, parameters: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$baseUrl/catalogo".toHttpUrl().newBuilder()
            .apply(parameters)
            .addQueryParameter("pagina", page.toString())
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asDocument()
        return MangasPage(document.workCards(), document.extractNextJs<PaginationDto>()!!.hasNextPage())
    }

    // Catalogue, scan and author pages share these cards; the first label is the work's type
    private fun Document.workCards() = select("div.ot")
        .filterNot { card -> card.selectFirst(".ot__etq .etiqueta")?.text() == NOVEL }
        .map { card ->
            SManga.create().apply {
                val link = card.selectFirst("a.ot__titulo")!!
                setUrlWithoutDomain(link.absUrl("href"))
                title = link.text()
                thumbnailUrl = card.selectFirst("img")?.absUrl("src")
            }
        }

    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host) return MangasPage(emptyList(), false)
        return when (url.pathSegments.first()) {
            "catalogo" -> getCatalog(page) {
                url.queryParameterNames.filter { it != "pagina" && it != "vista" }.forEach { name ->
                    url.queryParameterValues(name).forEach { addQueryParameter(name, it) }
                }
            }

            // Author and scan pages list all their works at once
            "autor", "scan" -> MangasPage(client.get(url, Fetch.DOCUMENT).asDocument().workCards(), false)

            else -> super.getMangasByUrl(url, page)
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val segments = url.pathSegments
        if (segments.size < 2 || segments[0] != "obra") return null
        val manga = SManga.create().apply { this.url = "/obra/${segments[1]}" }
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asDocument()
        // A missing work answers 200 with an "Obra no encontrada" page
        if (document.selectFirst("h1.obra-head__titulo") == null || document.info()["Tipo"] == NOVEL) return null
        return document.toSMangaDetails().apply {
            this.url = manga.url
            initialized = true
        }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asDocument()
        return SMangaUpdate(
            manga = document.toSMangaDetails(),
            chapters = document.extractNextJs<ChapterListDto>()!!
                .filas.flatMap { it.toSChapters() },
        )
    }

    private fun Document.toSMangaDetails() = SManga.create().apply {
        val info = info()
        title = selectFirst("h1.obra-head__titulo")!!.text()
        thumbnailUrl = selectFirst(".obra-head__cover img")?.absUrl("src")
        author = info["Autor"]
        artist = info["Arte"]
        genres = (listOfNotNull(info["Tipo"]) + select(".obra-head__generos a").map { it.text() })
        originalLanguage = when (info["Tipo"]?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        status = when (info["Estado"]) {
            "En emisión" -> SManga.Status.ONGOING
            "Finalizado" -> SManga.Status.COMPLETED
            "Pausado" -> SManga.Status.ON_HIATUS
            "Cancelado" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
        description = MarkdownDescription.Builder()
            .info(info["Tipo"])
            .description(selectFirst(".sinopsis__texto"))
            .build()
        rating = SManga.Rating.of(definitions(".obra-metricas")["Nota media"]?.replace(',', '.')?.toDouble(), max = 10)
        extraInfo = listOf(
            SManga.ExtraInfo("Publicada", info["Publicada"]),
            SManga.ExtraInfo("Scan", select(".obra-credito__scan a").map { it.text() }),
        )
        altTitles = listOfNotNull(selectFirst(".obra-head__autor i")?.textOrNull())
        externalLinks = select(".info-links a").mapNotNull { link -> link.selectFirst("span")?.let { SManga.ExternalLink(it.text(), link.absUrl("href")) } }
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asDocument()
        .select("ul.similares a.cover-card__link")
        .filterNot { it.selectFirst(".cover-card__badge")?.text() == NOVEL }
        .map { link ->
            SManga.create().apply {
                setUrlWithoutDomain(link.absUrl("href"))
                title = link.selectFirst(".cover-card__title")!!.text()
                thumbnailUrl = link.selectFirst("img")?.absUrl("src")
            }
        }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        // Chapters a scan reserved for users with an account or for its followers
        document.selectFirst(".puerta-scan .aviso-scan__txt > span")?.text()?.let { reason ->
            val action = if ("seguidores" in reason) "Inicia sesión y sigue al scan en WebView" else "Inicia sesión en WebView"
            throw Exception("$reason $action para leerlo.")
        }
        return document.extractNextJs<ReaderDto>()!!
            .servidores.first().paginas
            .mapIndexed { i, url -> Page(i, imageUrl = url) }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/catalogo", Fetch.DOCUMENT).asJsoup()
        .extractNextJs<FilterDataDto>()!!
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = getFilters(data?.parseAs<FilterDataDto>())

    // The "Ficha" card (Tipo, Estado, Publicada, Autor, Arte, ...) and the metrics (Lecturas, Favoritos, Nota media)
    private fun Document.definitions(selector: String) = select("$selector > div").mapNotNull { row ->
        val term = row.selectFirst("dt") ?: return@mapNotNull null
        val definition = row.selectFirst("dd") ?: return@mapNotNull null
        term.text() to definition.text()
    }.toMap()

    private fun Document.info() = definitions(".info-card dl")

    // Next.js streams late parts of the page as hidden chunks that client JS moves into <template> placeholders
    private fun Response.asDocument(): Document = asJsoup().apply {
        select("div[hidden][id^=S:]").forEach { chunk ->
            val placeholder = getElementById("P:${chunk.id().removePrefix("S:")}") ?: return@forEach
            placeholder.parent()!!.insertChildren(placeholder.siblingIndex(), chunk.childNodes())
            placeholder.remove()
            chunk.remove()
        }
    }

    companion object {
        // Text novels, listed with the comics on the site
        private const val NOVEL = "Novela"
    }
}
