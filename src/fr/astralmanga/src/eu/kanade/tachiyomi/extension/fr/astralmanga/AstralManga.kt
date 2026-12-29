package eu.kanade.tachiyomi.extension.fr.astralmanga

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Source
abstract class AstralManga : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = addInterceptor { chain ->
        val request = chain.request()
        val response = chain.proceed(request)
        if (response.code != 403 || request.url.host != CDN_HOST) return@addInterceptor response

        // The media cookie, which every answer of the site sets, lasts two hours
        response.close()
        chain.proceed(request.newBuilder().url("$baseUrl/api/mangas?pageSize=1").fetch(Fetch.XHR).build()).close()
        chain.proceed(request)
    }

    // The site's "Popularité"
    override suspend fun getPopularMangaList(page: Int) = getCatalog(page) {
        addQueryParameter("sortBy", "note")
        addQueryParameter("sortOrder", "desc")
    }

    // The catalog has no sort by date of the last chapter, only the home page lists the last releases
    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val mangas = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
            .select("h2:contains(Dernières sorties) + div > div")
            .map { card ->
                val link = card.selectFirst("a[href^=/manga/]:not(:has(img))")!!
                SManga(
                    url = link.attr("href"),
                    title = link.text(),
                    thumbnailUrl = card.selectFirst("img")!!.absUrl("src"),
                )
            }
        return MangasPage(mangas, false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getCatalog(page) {
        if (query.isNotBlank()) addQueryParameter("query", query.trim())
        filters.filterIsInstance<UrlFilter>().forEach { it.addToUrl(this) }
    }

    private suspend fun getCatalog(page: Int, parameters: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$baseUrl/api/mangas".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("pageSize", PAGE_SIZE.toString())
            .apply(parameters)
            .build()
        val catalog = client.get(url, Fetch.XHR).parseAs<CatalogDto>()
        return MangasPage(catalog.mangas.map { it.toSManga() }, page * PAGE_SIZE < catalog.total)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val id = url.pathSegments.getOrNull(1)
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.first() != "manga" || id.isNullOrEmpty()) return null
        return getDetails("$baseUrl/manga/$id").toSManga().apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val details = getDetails(getMangaUrl(manga))
        return SMangaUpdate(details.toSManga(), details.toSChapters())
    }

    private suspend fun getDetails(url: String) = client.get(url, Fetch.DOCUMENT).extractNextJs<DetailsDto>()!!

    override val supportsRelatedMangas = true

    override val supportRelatedMangasBySearch = true

    // Only the similar titles say how many genres they share with this one
    override suspend fun getRelatedMangaList(manga: SManga) = client.get(getMangaUrl(manga), Fetch.DOCUMENT)
        .extractNextJs<List<MangaDto>> { it is JsonArray && (it.firstOrNull() as? JsonObject)?.containsKey("commonCount") == true }
        .orEmpty()
        .map { it.toSManga() }

    override suspend fun getPageList(chapter: SChapter) = client.get(getChapterUrl(chapter), Fetch.DOCUMENT)
        .extractNextJs<List<PageDto>>()!!
        .sortedBy { it.orderId }
        .mapIndexed { i, page -> Page(i, imageUrl = page.link) }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/catalog", Fetch.DOCUMENT)
        .extractNextJs<List<GenreDto>>()!!
        .filter { it.enabled }
        .map { it.name }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = getFilters(data?.parseAs<List<String>>())

    companion object {
        private const val PAGE_SIZE = 12
    }
}
