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
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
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
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val catalog = document.extractNextJs<CatalogDto>()!!
        return MangasPage(document.workCards(catalog.previousWorks()), catalog.hasNextPage())
    }

    // Author pages still have the site's old cards. Both kinds name the work's type first
    private fun Document.workCards(skip: Int = 0) = select(".v-obra, .ot")
        .drop(skip)
        .filterNot { it.selectFirst(".v-sub, .ot__etq")!!.text().startsWith(NOVEL) }
        .map { card ->
            SManga(
                url = getUrlWithoutDomain(card.selectFirst("a")!!.absUrl("href")),
                title = card.selectFirst(".v-obra-t, .ot__titulo")!!.text(),
                thumbnailUrl = card.selectFirst("img")?.absUrl("src"),
            )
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
            "autor", "scan" -> MangasPage(client.get(url, Fetch.DOCUMENT).asJsoup().workCards(), false)

            else -> super.getMangasByUrl(url, page)
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val slug = url.pathSegments.getOrNull(1)
        if (url.pathSegments.first() != "obra" || slug.isNullOrEmpty()) return null
        val manga = SManga(url = "/obra/$slug", title = "")
        return client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup().toSManga(manga.url)
            .takeIf { it.genres.first() != NOVEL }
            ?.apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = document.toSManga(manga.url),
            chapters = document.extractNextJs<ChapterListDto>()!!
                .filas.flatMap { it.toSChapters() },
        )
    }

    private fun Document.toSManga(url: String): SManga {
        // "Manga · En emisión · 2006", with "+18" at the end for adult works
        val heading = selectFirst(".v-fi-t p")!!.text().split(" · ")
        val type = heading.first()
        return SManga(
            url = url,
            title = selectFirst(".v-fi-t h1")!!.text(),
            altTitles = listOfNotNull(selectFirst(".v-fi-aut .v-solo-e")?.text()?.removeSuffix(" ·")),
            thumbnailUrl = selectFirst(".v-fi-d img")?.absUrl("src"),
            artist = definition("Arte"),
            author = definition("Autor"),
            status = when (definition("Estado")) {
                "En emisión" -> SManga.Status.ONGOING
                "Finalizado" -> SManga.Status.COMPLETED
                "Pausado" -> SManga.Status.ON_HIATUS
                "Cancelado" -> SManga.Status.CANCELLED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = comicTypeLanguage(type),
            contentRating = if ("+18" in heading) SManga.ContentRating.Adults else null,
            rating = SManga.Rating.of(definition("nota media")?.replace(',', '.')?.toDouble(), max = 10),
            description = MarkdownDescription.Builder()
                .info(type)
                .description(selectFirst(".v-sino"))
                .build(),
            genres = listOf(type) + select(".v-fi-g a").map { it.text() },
            externalLinks = select(".v-fi-x a").map { SManga.ExternalLink(it.selectFirst("span")!!.text(), it.absUrl("href")) },
            extraInfo = listOf(
                SManga.ExtraInfo("Publicada", definition("Publicada")),
                SManga.ExtraInfo("Scan", select(".v-scans strong").map { it.text() }),
            ),
            stats = SManga.Stats(
                views = definition("lecturas")?.parseCount(),
                followers = definition("favorito")?.parseCount(),
            ),
        )
    }

    // A count of one has its label in the singular ("favorito")
    private fun Document.definition(term: String) = selectFirst("dt:contains($term) + dd")?.text()

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup().workCards()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        // Chapters a scan reserved for users with an account or for its followers
        document.selectFirst(".v-reserva p")?.let { notice ->
            notice.select("span").remove()
            val reason = notice.text()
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

    companion object {
        // Text novels, listed with the comics on the site
        private const val NOVEL = "Novela"
    }
}
