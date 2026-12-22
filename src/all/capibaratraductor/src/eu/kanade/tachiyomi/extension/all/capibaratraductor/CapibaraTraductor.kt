package eu.kanade.tachiyomi.extension.all.capibaratraductor

import android.webkit.WebResourceResponse
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.utils.WebViewTimeoutException
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.ByteArrayInputStream
import java.io.IOException

@Source
abstract class CapibaraTraductor :
    KeiSource(),
    ConfigurableSource {

    private val baseUrlHost get() = baseUrl.toHttpUrl().host

    private val preferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = apply {
        rateLimit(3) { it.host == baseUrlHost }
        addInterceptor(::authorizationInterceptor)
    }

    private fun authorizationInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()

        val token = sessionToken

        if (token == null || request.url.host != baseUrlHost) return chain.proceed(request)

        val newRequest = request.newBuilder()
            .header("Authorization", "Bearer $token")
            .build()

        return chain.proceed(newRequest)
    }

    private val sessionToken
        get() = client.cookieJar.loadForRequest(baseUrl.toHttpUrl())
            .firstOrNull { it.name == "token" }
            ?.value

    private fun getScanHeaders(organizationSlug: String): Headers = headersBuilder()
        .set("x-organization", organizationSlug)
        .build()

    override suspend fun getPopularMangaList(page: Int): MangasPage = parseMangaList(mangaListUrl(page).addQueryParameter("order", "popular").build(), page, headers)

    override suspend fun getLatestMangaList(page: Int): MangasPage = parseMangaList(mangaListUrl(page).addQueryParameter("order", "latest").build(), page, headers)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = mangaListUrl(page)
        val headers = headersBuilder()

        filters.forEach { filter ->
            when (filter) {
                is QueryFilter -> filter.selected?.let { url.setQueryParameter(filter.parameter, it) }
                is QueryCheckBox -> if (filter.state) url.addQueryParameter(filter.parameter, filter.value)
                is SortFilter -> {
                    url.addQueryParameter("order", filter.order)
                    url.addQueryParameter("dir", filter.direction)
                }
                is ScanlatorFilter -> filter.selected?.let { headers["x-organization"] = it }
                is GenreFilter -> {
                    if (filter.included.isNotEmpty()) url.addQueryParameter("genre", filter.included.joinToString(","))
                    if (filter.excluded.isNotEmpty()) url.addQueryParameter("excludeGenre", filter.excluded.joinToString(","))
                }
                else -> {}
            }
        }

        if (query.isNotBlank()) url.setQueryParameter("search", query)

        return parseMangaList(url.build(), page, headers.build())
    }

    private fun mangaListUrl(page: Int) = "$baseUrl/api/manga-custom".toHttpUrl().newBuilder()
        .addQueryParameter("page", page.toString())
        .addQueryParameter("limit", PAGE_LIMIT.toString())
        .addQueryParameter("type", COMIC_TYPE_CODES)

    private suspend fun parseMangaList(url: HttpUrl, page: Int, headers: Headers): MangasPage {
        val result = client.get(url, headers, Fetch.XHR).parseAs<Data<SeriesListDto>>()

        val mangas = result.data.items.map { it.toSManga() }
        val hasNextPage = page < result.data.maxPage

        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrlHost) return null
        // Adult series are linked under /red/
        val segments = url.pathSegments.let { if (it.firstOrNull() == "red") it.drop(1) else it }
        if (segments.size < 3 || segments[1] != "manga" || segments[2].isEmpty()) return null
        val seriesSlug = segments[2]

        if (segments[0] == "joint") {
            val series = getApi<SeriesDto>("joint/$seriesSlug", headers).data
            return series.toSManga(series.leaderSlug()).apply {
                memo = jointMemo(seriesSlug)
                initialized = true
            }
        }

        val manga = SManga(url = "$seriesSlug/${segments[0]}", title = "")
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override fun getMangaUrl(manga: SManga): String {
        manga.jointSlug()?.let { return "$baseUrl/joint/manga/$it" }

        val (seriesSlug, organizationSlug) = manga.url.split("/", limit = 2)
        return "$baseUrl/$organizationSlug/manga/$seriesSlug"
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val organizationSlug = manga.url.substringAfter("/")
        val series = fetchSeries(manga)

        val details = series.toSManga(organizationSlug).apply {
            memo = JsonObject(manga.memo + memo)
        }
        val jointSlug = details.jointSlug()

        val showLocked = preferences.getBoolean(SHOW_LOCKED_PREF, false)

        return SMangaUpdate(details, series.toSChapters(manga.url, jointSlug, showLocked, sessionToken != null))
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val (chapterSlug, seriesSlug, organizationSlug) = chapter.url.split("/", limit = 3)

        return chapter.jointSlug()?.let { "$baseUrl/joint/manga/$it/chapters/$chapterSlug" }
            ?: "$baseUrl/$organizationSlug/manga/$seriesSlug/chapters/$chapterSlug"
    }

    private fun SManga.jointSlug() = memo[MEMO_JOINT_SLUG]?.stringOrNull

    // Chapters stored before jointSlug was saved only have the jointId
    private fun SChapter.jointSlug() = memo["jointId"]?.let { memo[MEMO_JOINT_SLUG]?.stringOrNull ?: url.split("/")[1] }

    // The site's reader decodes the page tokens and removes decoy pages, read its result
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (chapterSlug, seriesSlug, organizationSlug) = chapter.url.split("/", limit = 3)
        val seriesPath = chapter.jointSlug()?.let { "joint/$it" } ?: "manga-custom/$seriesSlug"

        // Surfaces login errors, previews and empty chapters, which the reader only shows on screen
        val result = getApi<JsonArray>("$seriesPath/chapter/$chapterSlug/pages", getScanHeaders(organizationSlug))
        if (result.lock != null) throw Exception("Capítulo anticipado para suscriptores. Inicia sesión en WebView con una cuenta suscrita")
        if (result.data.isEmpty()) return emptyList()

        val script = javaClass.getResource("/assets/page_list.js")!!.readText()
        val urls = try {
            runWebView<List<String>> {
                blockImages = true
                userAgent = headers["User-Agent"]!!
                // Keeps the site's ads out, but not Cloudflare's challenge
                interceptRequest { request ->
                    val host = request.url.host
                    if (host == null || host == baseUrlHost || host.endsWith(".$baseUrlHost") || host == "challenges.cloudflare.com") {
                        null
                    } else {
                        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                }
                poll {
                    evaluateJs(script) { result ->
                        result.parseAs<List<String>?>()?.let(::resolve)
                    }
                }
                loadUrl(getChapterUrl(chapter))
            }
        } catch (_: WebViewTimeoutException) {
            throw Exception("No se pudo cargar el capítulo, ábrelo en WebView")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw IOException(e.message, e)
        }

        return urls.mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val ids = fetchSeries(manga).usersAlsoReadMangaCustomIds ?: return emptyList()
        val url = "$baseUrl/api/manga-custom".toHttpUrl().newBuilder()
            .addQueryParameter("ids", ids)
            .addQueryParameter("type", COMIC_TYPE_CODES)
            .build()

        return client.get(url, Fetch.XHR).parseAs<Data<SeriesListDto>>().data.items.map { it.toSManga() }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = coroutineScope {
        val sfwScans = async { fetchAllScans(includeNsfw = false) }
        val nsfwScans = async { fetchAllScans(includeNsfw = true) }
        val genres = async { client.get("$baseUrl/api/genre", Fetch.XHR).parseAs<Data<List<NameDto>>>().data }
        val demographies = async { client.get("$baseUrl/api/demography", Fetch.XHR).parseAs<Data<List<FilterOptionDto>>>().data }

        val scans = (sfwScans.await() + nsfwScans.await())
            .distinctBy { it.second }
            .sortedBy { it.first }

        FilterData(
            scans = scans,
            genres = genres.await().map { it.name },
            demographies = demographies.await().map { it.name to it.slug },
        ).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val all = "Todos" to null
        val filterData = data?.parseAs<FilterData>()

        return FilterList(
            listOfNotNull<Filter<*>>(
                filterData?.let { ScanlatorFilter("Scanlator", listOf(all) + it.scans) },
                QueryFilter("Tipo", "type", listOf(all) + COMIC_TYPES),
                QueryFilter(
                    "Estado",
                    "status",
                    listOf(all) + listOf(
                        "En curso" to "ongoing",
                        "Finalizado" to "completed",
                        "En pausa" to "hiatus",
                        "Cancelado" to "cancelled",
                    ),
                ),
                QueryFilter(
                    "Contenido",
                    "nsfw",
                    listOf(all, "Sin contenido adulto" to "false", "Solo adulto" to "true"),
                ),
                QueryFilter(
                    "Actividad",
                    "active",
                    listOf(all, "Últimos 7 días" to "7", "Últimos 30 días" to "30"),
                ),
                QueryFilter(
                    "Capítulos",
                    "minChapters",
                    listOf(all, "10+" to "10", "50+" to "50", "100+" to "100"),
                ),
                QueryCheckBox("One-shot", "isOneShot", "true"),
                QueryCheckBox("Tiene anime", "anime", "1"),
                QueryCheckBox("Proyectos joint", "joints", "1"),
                filterData?.let {
                    QueryFilter(
                        "Demografía",
                        "demography",
                        listOf(all) + it.demographies,
                    )
                },
                filterData?.let {
                    GenreFilter(
                        "Géneros",
                        it.genres.map { name -> GenreOption(name, name) },
                    )
                },
                SortFilter(
                    "Ordenar por",
                    listOf(
                        "Popularidad" to "popular",
                        "Recientes" to "latest",
                        "Nuevos" to "newest",
                        "Más capítulos" to "most_chapters",
                        "Título" to "alphabetical",
                    ),
                ),
            ),
        )
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = SHOW_LOCKED_PREF
            title = "Mostrar capítulos anticipados"
            summary = "Capítulos que solo los suscriptores pueden leer completos"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    private suspend fun fetchAllScans(includeNsfw: Boolean): List<Pair<String, String>> {
        val scans = mutableListOf<Pair<String, String>>()
        var page = 1

        while (true) {
            val url = "$baseUrl/api/landing/scans".toHttpUrl().newBuilder()
                .addQueryParameter("page", page.toString())
                .addQueryParameter("sort", "name")
                .addQueryParameter("limit", "100")
                .apply {
                    if (includeNsfw) {
                        addQueryParameter("includeNSFW", "true")
                    }
                }
                .build()

            val response = client.get(url, Fetch.XHR)
                .parseAs<Data<ScanListDto>>()
                .data

            scans += response.items.map { it.name to it.id }

            if (!response.hasNextPage()) {
                break
            }

            page++
        }

        return scans
    }

    private suspend fun fetchSeries(manga: SManga): SeriesDto {
        val (seriesSlug, organizationSlug) = manga.url.split("/", limit = 2)
        val seriesPath = manga.jointSlug()?.let { "joint/$it" } ?: "manga-custom/$seriesSlug"

        return getApi<SeriesDto>(seriesPath, getScanHeaders(organizationSlug)).data
    }

    // API errors, such as the login one, carry their message in a JSON body
    private suspend inline fun <reified T> getApi(path: String, headers: Headers): Data<T> {
        val response = client.get("$baseUrl/api/$path", headers, Fetch.XHR, ensureSuccess = false)
        return response.use {
            if (!it.isSuccessful && it.body.contentType()?.subtype != "json") throw HttpException(it.code)
            it.parseAs()
        }
    }

    companion object {
        private const val PAGE_LIMIT = 36
        private const val SHOW_LOCKED_PREF = "show_locked_chapters"
        private val COMIC_TYPES = listOf(
            "Manga" to "manga",
            "Manhwa" to "manhwa",
            "Manhua" to "manhua",
            "Cómic" to "comic",
            "Doujin" to "doujin",
        )
        private val COMIC_TYPE_CODES = COMIC_TYPES.joinToString(",") { it.second }
    }
}
