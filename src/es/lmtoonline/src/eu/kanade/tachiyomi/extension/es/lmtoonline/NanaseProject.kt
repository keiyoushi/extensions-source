package eu.kanade.tachiyomi.extension.es.lmtoonline

import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.string
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.text.Normalizer

@Source
abstract class NanaseProject : KeiSource() {

    // Visitors can switch to the "classic" interface, which has other markup
    override fun OkHttpClient.Builder.configureClient() = addCookie("nanase-interface" to "beta")

    private val rscHeaders get() = headersBuilder().set("RSC", "1").build()

    // The site's featured series first, then the whole catalogue
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        if (page > 1) return getCatalog(page - 1) { addQueryParameter("sort", "rating") }

        val document = client.get("$baseUrl/destacados", Fetch.DOCUMENT).asJsoup()
        return MangasPage(document.parseCards(), true)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val document = client.get("$baseUrl/actualizaciones?page=$page", Fetch.DOCUMENT).asJsoup()
        return MangasPage(document.parseCards(), document.selectFirst("main a[href$='?page=${page + 1}']") != null)
    }

    private fun Document.parseCards() = select("main article").map { card ->
        SManga(
            url = card.selectFirst("a[href^=/manga/]")!!.absUrl("href").toHttpUrl().pathSegments[1],
            title = card.selectFirst("h2")!!.text(),
            thumbnailUrl = card.selectFirst("img")?.absUrl("src"),
        )
    }.distinctBy { it.url }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        filters.firstInstanceOrNull<ScanFilter>()?.selected?.let { return getScanProjects(it, query) }

        return getCatalog(page) {
            if (query.isNotEmpty()) addQueryParameter("q", query)
            filters.firstInstanceOrNull<GenreFilter>()?.state
                ?.filter { it.state }
                ?.forEach { addQueryParameter("genre", it.name) }
            filters.filterIsInstance<SelectFilter>().forEach { filter ->
                filter.selected?.let { addQueryParameter(filter.parameter, it) }
            }
            if (filters.firstInstanceOrNull<ReverseFilter>()?.state == true) addQueryParameter("reverse", "1")
        }
    }

    private suspend fun getScanProjects(slug: String, query: String): MangasPage {
        val scan = client.get("$baseUrl/scan/$slug", rscHeaders, Fetch.XHR).extractNextJs<ScanPageDto>()
            ?: throw Exception("Scan no disponible, elige otro")
        val search = query.trim().normalized()
        val mangas = scan.projects.map { it.toSManga() }.filter { search in it.title.normalized() }
        return MangasPage(mangas, false)
    }

    // The site's search ignores accents
    private fun String.normalized() = Normalizer.normalize(this, Normalizer.Form.NFD).replace(DIACRITICS, "").lowercase()

    private suspend fun getCatalog(page: Int, parameters: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$baseUrl/series".toHttpUrl().newBuilder().apply(parameters).apply {
            if (page > 1) addQueryParameter("page", page.toString())
        }.build()

        val catalog = client.get(url, rscHeaders, Fetch.XHR).extractNextJs<CatalogDto>()!!
        return MangasPage(catalog.mangas.map { it.toSManga() }, catalog.hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "manga") return null
        val slug = url.pathSegments.getOrNull(1) ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val page = document.extractNextJs<MangaPageDto>()!!
        return SMangaUpdate(document.parseDetails(manga.url, page.description), page.chapters.flatMap { it.toSChapters(manga.url) })
    }

    private fun Document.parseDetails(slug: String, description: String?): SManga {
        val facts = select("dl > div").associate { it.selectFirst("dt")!!.text() to it.selectFirst("dd")!!.text() }
        val type = facts["Tipo"]
        val isAdult = selectFirst("h1 ~ div > b:contains(+18)") != null

        return SManga(
            url = slug,
            title = selectFirst("h1")!!.text(),
            altTitles = selectFirst("h1 ~ p")?.text()?.split(" / ").orEmpty(),
            thumbnailUrl = selectFirst("img[alt^=Portada de]")?.absUrl("src"),
            author = facts["Autor"]?.takeIf { it != "Sin dato" },
            status = when (facts["Estado"]) {
                "En emisión" -> SManga.Status.ONGOING
                "Finalizado" -> SManga.Status.COMPLETED
                "Pausado" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = comicTypeLanguage(type),
            contentRating = if (isAdult) SManga.ContentRating.Adults else null,
            rating = SManga.Rating.of(facts["Calificación"]?.substringBefore("/")?.toDoubleOrNull(), max = 10),
            description = MarkdownDescription.Builder().description(description?.takeIf { it != "Sin descripción." }).build(),
            genres = listOfNotNull(
                type,
                facts["Demografía"],
                "+18".takeIf { isAdult },
            ) + select("h1 ~ div > a[href^=/genero/]").eachText(),
            updateStrategy = if (type == "One-shot") UpdateStrategy.ONLY_FETCH_ONCE else UpdateStrategy.ALWAYS_UPDATE,
            stats = SManga.Stats(views = facts["Vistas"]?.parseCount()),
        )
    }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/manga/${chapter.url}" +
        chapter.memo["scan"]?.let { "?scan=${it.string}" }.orEmpty()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val reader = client.get(getChapterUrl(chapter), rscHeaders, Fetch.XHR).extractNextJs<ReaderDto>()
            ?: throw Exception("Capítulo no disponible, actualiza la lista de capítulos")
        return reader.pages.mapIndexed { index, image -> Page(index, imageUrl = image) }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/scans", Fetch.DOCUMENT).asJsoup()
        // Scans without projects have no manga link
        return document.select("article:has(a[href^=/manga/])").map { card ->
            ScanDto(
                slug = card.selectFirst("a[href^=/scan/]")!!.absUrl("href").toHttpUrl().pathSegments[1],
                name = card.selectFirst("h2")!!.text(),
            )
        }.sortedBy { it.name.lowercase() }.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        buildList {
            add(SortFilter())
            add(ReverseFilter())
            add(StatusFilter())
            add(DemographicFilter())
            add(TypeFilter())
            add(AdultFilter())
            add(GenreFilter())
            data?.parseAs<List<ScanDto>>()?.let { scans ->
                add(Filter.Separator())
                add(Filter.Header("Al elegir un scan se ignoran los filtros de arriba"))
                add(ScanFilter(scans))
            }
        },
    )

    companion object {
        private val DIACRITICS = Regex("""\p{Mn}+""")
    }
}
