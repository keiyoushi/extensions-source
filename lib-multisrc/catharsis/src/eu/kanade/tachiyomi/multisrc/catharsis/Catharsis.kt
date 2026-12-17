package eu.kanade.tachiyomi.multisrc.catharsis

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.lib.cronet.cronet
import keiyoushi.lib.cronet.isCronet
import keiyoushi.lib.webviewpatch.ensureRequestedWithStripped
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.applicationContext
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

abstract class Catharsis : KeiSource() {

    override val altTitlesHeading = "Nombres alternativos"

    protected abstract val apiUrl: String

    // What the site's own API calls send
    protected abstract val apiHeaders: Headers

    // First path segment of a series page
    protected abstract val mangaPath: String

    protected abstract fun mangaKey(manga: MangaDto): String

    // Type for series whose `tipo` is null
    protected open val defaultType: String? = null

    // The source's reader interceptors, ahead of the theme's pacing and Cronet
    protected abstract fun OkHttpClient.Builder.addReaderInterceptors(): OkHttpClient.Builder

    // The backend rejects non-browser TLS with CLIENT_NOT_ALLOWED
    final override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addReaderInterceptors()
        .rateLimit(3, 1.seconds) { it.host == baseUrl.toHttpUrl().host && it.pathSegments.first() != "assets" && !it.encodedPath.startsWith("/lector/p/") }
        .cronet()

    override suspend fun getPopularMangaList(page: Int) = searchMangas(page, "", "-n_visitas", null, null, null, emptyList())

    override suspend fun getLatestMangaList(page: Int) = searchMangas(page, "", "-fecha_ultimo_capitulo", null, null, null, emptyList())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genres = filters.firstInstanceOrNull<GenreFilter>()?.state.orEmpty().filter { it.state }.map { it.id }
        return searchMangas(
            page = page,
            query = query,
            sort = filters.firstInstance<SortFilter>().value,
            status = filters.firstInstance<StatusFilter>().value,
            letter = filters.firstInstance<LetterFilter>().value,
            scan = filters.firstInstanceOrNull<ScanFilter>()?.value,
            genres = genres,
        )
    }

    private suspend fun searchMangas(page: Int, query: String, sort: String, status: String?, letter: String?, scan: String?, genres: List<String>): MangasPage {
        val url = "$apiUrl/mangas".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", PAGE_SIZE.toString())
            if (query.isNotBlank()) addQueryParameter("name", query.trim())
            if (genres.isNotEmpty()) addQueryParameter("genre", genres.joinToString("|"))
            status?.let { addQueryParameter("status", it) }
            letter?.let { addQueryParameter("letter", it) }
            scan?.let { addQueryParameter("scan", it) }
            addQueryParameter("sort", sort)
        }.build()
        val result = client.get(url, apiHeaders, Fetch.XHR).parseAs<MangaListDto>()
        return MangasPage(
            result.data.filterNot { it.isNovel }.map { it.toSManga(mangaKey(it), baseUrl, defaultType) },
            page < result.totalPages,
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.getOrNull(0) != mangaPath) return null
        val key = url.pathSegments.getOrNull(1) ?: return null
        val dto = seriesDetails(key).parseAs<MangaDto>()
        return dto.toSManga(mangaKey(dto), baseUrl, defaultType).apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/$mangaPath/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val details = seriesDetails(manga.url)
        val dto = details.parseAs<MangaDto>()
        return SMangaUpdate(
            dto.toSManga(mangaKey(dto), baseUrl, defaultType),
            details.parseAs<MangaChaptersDto>().capitulos
                .filter { it.estado == null || it.estado == "publicado" }
                .sortedWith(compareByDescending<ChapterDto> { it.temporada }.thenByDescending { it.numero })
                .map { it.toSChapter(mangaKey(dto), dto.scanlator, chapterDate(it)) },
        )
    }

    // The series with its chapters
    protected open suspend fun seriesDetails(key: String): JsonElement = client.get("$apiUrl/mangas/$key", apiHeaders, Fetch.XHR).parseAs()

    protected open fun chapterDate(chapter: ChapterDto) = Instant.tryParse(chapter.fechaPublicacion ?: chapter.dateCreated)

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = coroutineScope {
        val genres = async { client.get("$apiUrl/mangas/genres", apiHeaders, Fetch.XHR).parseAs<List<GenreDto>>() }
        val scans = async { client.get("$apiUrl/mangas/scans", apiHeaders, Fetch.XHR).parseAs<List<ScanFilterDto>>() }
        FilterDataDto(genres.await(), scans.await()).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filterData = data?.parseAs<FilterDataDto>()
        return FilterList(
            buildList {
                add(SortFilter())
                add(StatusFilter())
                add(LetterFilter())
                filterData?.scans?.takeIf { it.isNotEmpty() }?.let { scans ->
                    add(ScanFilter(scans.map { it.nombre to it.id.toString() }))
                }
                filterData?.genres?.takeIf { it.isNotEmpty() }?.let { genres ->
                    add(GenreFilter(genres.map { GenreCheckBox(it.nombre, it.id) }))
                }
            },
        )
    }

    // Readies the app's WebView for logging in, as soon as the source loads
    private val webViewReady = CoroutineScope(Dispatchers.IO).async {
        ensureRequestedWithStripped(applicationContext)
    }

    // The site wants the user's login, which they give in the app's WebView
    protected suspend fun loginRequired(): Nothing {
        webViewReady.await()
        throw IOException(LOGIN_TO_READ)
    }

    protected fun Response.apiError(): ApiErrorDto? {
        if (header("Content-Type")?.startsWith("application/json") != true) {
            close()
            return null
        }
        return parseAs<ApiErrorDto>()
    }

    protected fun Response.ensureSiteSuccess(): Response {
        if (!isSuccessful) throw siteError(apiError()?.code)
        return this
    }

    protected fun Response.siteError(apiCode: String?, status: Int = code): Exception = siteMessage(apiCode, isCronet)?.let(::Exception) ?: HttpException(status)

    // Message for the user for a site error code; [cronet]: the refused request went through Cronet
    protected fun siteMessage(apiCode: String?, cronet: Boolean = true): String? = when (apiCode) {
        "CLIENT_NOT_ALLOWED" -> if (cronet) {
            "El sitio rechazó la conexión de la app; inténtalo más tarde"
        } else {
            "Dispositivo no compatible: hace falta Cronet (Google Play Services)"
        }
        "DATACENTER_BLOCKED" -> "Desactiva la VPN o el proxy para leer en este sitio"
        "EARLY_ACCESS" -> "Este capítulo aún está en acceso anticipado en el sitio; vuelve más tarde"
        "LOGIN_REQUIRED" -> LOGIN_TO_READ
        else -> null
    }

    companion object {
        private const val PAGE_SIZE = 24
    }
}

const val READER_CHANGED = "El lector del sitio cambió, actualiza la extensión"
const val LOGIN_TO_READ = "Inicia sesión en WebView para leer este capítulo"
