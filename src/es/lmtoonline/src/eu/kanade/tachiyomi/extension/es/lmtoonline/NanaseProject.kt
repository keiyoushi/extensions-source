package eu.kanade.tachiyomi.extension.es.lmtoonline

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
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.string
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class NanaseProject : KeiSource() {

    private val rscHeaders get() = headersBuilder().set("RSC", "1").build()

    override suspend fun getPopularMangaList(page: Int) = getListing(page, "destacados", "rating")

    override suspend fun getLatestMangaList(page: Int) = getListing(page, "actualizaciones", "recent")

    // The site's own single page first, then the whole catalogue
    private suspend fun getListing(page: Int, path: String, sort: String): MangasPage {
        if (page > 1) return getCatalog(page - 1) { addQueryParameter("sort", sort) }

        val document = client.get("$baseUrl/$path", Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("main a[href^=/manga/]").map { card ->
            SManga(
                url = card.absUrl("href").toHttpUrl().pathSegments[1],
                title = card.selectFirst("h3")!!.text(),
                thumbnailUrl = card.selectFirst("img")?.absUrl("src"),
            )
        }
        return MangasPage(mangas.distinctBy { it.url }, true)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getCatalog(page) {
        if (query.isNotEmpty()) addQueryParameter("q", query)
        filters.firstInstanceOrNull<GenreFilter>()?.state
            ?.filter { it.state }
            ?.forEach { addQueryParameter("genre", it.name) }
        filters.filterIsInstance<SelectFilter>().forEach { filter ->
            filter.selected?.let { addQueryParameter(filter.parameter, it) }
        }
        if (filters.firstInstanceOrNull<ReverseFilter>()?.state == true) addQueryParameter("reverse", "1")
    }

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
        return getMangaPage(slug)?.manga?.toSManga()?.apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val page = getMangaPage(manga.url) ?: throw Exception("Serie no encontrada, búscala de nuevo en la fuente")
        return SMangaUpdate(page.manga.toSManga(), page.chapters.flatMap { it.toSChapters(manga.url) })
    }

    private suspend fun getMangaPage(slug: String) = client.get("$baseUrl/manga/$slug", rscHeaders, Fetch.XHR).extractNextJs<MangaPageDto>()

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/manga/${chapter.url}" +
        chapter.memo["scan"]?.let { "?scan=${it.string}" }.orEmpty()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val reader = client.get(getChapterUrl(chapter), rscHeaders, Fetch.XHR).extractNextJs<ReaderDto>()
            ?: throw Exception("Capítulo no disponible, actualiza la lista de capítulos")
        return reader.pages.mapIndexed { index, image -> Page(index, imageUrl = image) }
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        SortFilter(),
        ReverseFilter(),
        StatusFilter(),
        DemographicFilter(),
        TypeFilter(),
        AdultFilter(),
        GenreFilter(),
    )
}
