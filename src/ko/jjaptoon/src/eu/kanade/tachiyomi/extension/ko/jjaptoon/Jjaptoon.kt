package eu.kanade.tachiyomi.extension.ko.jjaptoon

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.int
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import kotlin.time.Duration.Companion.minutes

@Source
abstract class Jjaptoon : KeiSource() {

    @Volatile
    private var imageApi: ImageApi? = null

    // The site gives the links of 120 images a minute
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::renewImageLink)
        .rateLimit(115, 1.minutes) { it.encodedPath == IMAGE_API }

    // Image links work for an hour, while the app keeps the covers and the pages of a chapter longer
    private fun renewImageLink(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        if (url.pathSegments.first() != "prod-obj") return chain.proceed(request)
        if (url.query == null) return chain.proceed(request.newBuilder().url(getPageLink(chain, url)).build())

        val response = chain.proceed(request)
        val seriesId = url.fragment
        if (response.code != 403 || seriesId == null) return response
        response.close()
        val series = chain.getDocument("$baseUrl/comics/$seriesId").parseSeries()
        return chain.proceed(request.newBuilder().url(series.toSManga().thumbnailUrl!!).build())
    }

    private fun getPageLink(chain: Interceptor.Chain, url: HttpUrl): String {
        val api = getImageApi(chain)
        val request = Request.Builder()
            .url("$baseUrl$IMAGE_API")
            .headers(headersBuilder().addAll(api.headers).build())
            .post(api.requestBody(url.pathSegments.drop(1).joinToString("/")))
            .fetch(Fetch.XHR)
            .build()
        return api.decrypt(chain.proceed(request).parseAs<AnswerDto>().getOrThrow())
    }

    // The app opens a chapter it has the pages of without getPageList
    @Synchronized
    private fun getImageApi(chain: Interceptor.Chain): ImageApi = imageApi
        ?: ImageApi(chain.getDocument("$baseUrl/login")).also { imageApi = it }

    private fun Interceptor.Chain.getDocument(url: String): Document = proceed(Request.Builder().url(url).headers(headers).fetch(Fetch.DOCUMENT).build()).asJsoup()

    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> {
        // 짭툰.com, the fixed address that links to the numbered domain in use
        val document = client.get("https://xn--kd6b44m.com", Fetch.DOCUMENT).asJsoup()
        return listOf(document.selectFirst("a.address")!!.absUrl("href"))
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(popular = true)))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = if (query.isNotBlank()) {
            searchUrl(query)
        } else {
            "$baseUrl/comics".toHttpUrl().newBuilder().apply {
                filters.filterIsInstance<UriPartFilter>().forEach { filter ->
                    filter.value?.let { addQueryParameter(filter.param, it) }
                }
            }
        }.addQueryParameter("page", page.toString()).build()
        return client.get(url, Fetch.DOCUMENT).asJsoup().parseNuxt<SeriesListDto>("rows", "total").toMangasPage(page)
    }

    private fun searchUrl(query: String) = "$baseUrl/search".toHttpUrl().newBuilder().addQueryParameter("q", query.trim())

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host.removePrefix("www.")) return null
        if (url.pathSegments[0] != "comics" && url.pathSegments[0] != "reader") return null
        val id = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) } ?: return null
        return getMangaUpdate(SManga(url = "/comics/$id", title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    // Series saved before the site changed platform have a number that is now another series'
    private val SManga.hasOldUrl get() = !url.startsWith("/")

    override fun getMangaUrl(manga: SManga): String = if (manga.hasOldUrl) searchUrl(manga.title).toString() else super.getMangaUrl(manga)

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val current = if (manga.hasOldUrl) {
            getSearchMangaList(1, manga.title, FilterList()).mangas.firstOrNull { it.title == manga.title }
                ?: error("Title not found on the site")
        } else {
            manga
        }
        val series = client.get(getMangaUrl(current), Fetch.DOCUMENT).asJsoup().parseSeries()
        return SMangaUpdate(series.toSManga(), series.toSChapters())
    }

    private fun Document.parseSeries(): SeriesPageDto = parseNuxt("detail", "chapters")

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        // Chapters saved before the site changed platform have no address on it
        check(chapter.url.startsWith("/")) { "Refresh the chapter list" }
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val api = ImageApi(document).also { imageApi = it }
        return document.parseNuxt<ReaderPageDto>("chapter", "firstUrl").chapter.toPages(api.imageUrl)
    }

    override fun getFilterList(data: JsonElement?): FilterList = getFilters()

    // The page's data is a flat array, where objects and arrays hold the positions of their values
    private inline fun <reified T> Document.parseNuxt(vararg keys: String): T {
        val data = selectFirst("script#__NUXT_DATA__")!!.data().parseAs<JsonArray>()
        return data.unflatten(data.indexOfFirst { it is JsonObject && it.keys.containsAll(keys.asList()) }).parseAs()
    }

    private fun JsonArray.unflatten(index: Int): JsonElement = when (val value = getOrNull(index) ?: JsonNull) {
        is JsonObject -> JsonObject(value.mapValues { unflatten(it.value.int) })
        is JsonArray -> JsonArray(value.map { unflatten(it.int) })
        else -> value
    }

    companion object {
        private const val IMAGE_API = "/api/file/visitsign"
    }
}
