package eu.kanade.tachiyomi.extension.es.nexusscanlation

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.tryParse
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.util.Locale
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private const val TURNSTILE_SITE_KEY = "0x4AAAAAAC_eUdPLSlqjnfSJ"
private const val NOVEL_TYPE = "novel"

@Source
abstract class Nexusscanlation : KeiSource() {
    private val apiBaseUrl = "https://api.nexusscanlation.com/api/v1"

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(ImageInterceptor())
        // The server suspends an IP that opens more than 25 chapters in 5 minutes: at most 24, each waiting under 2 minutes
        .rateLimit(8, 105.seconds) { it.host == "api.nexusscanlation.com" && "capitulos" in it.pathSegments }
        .rateLimit(3) { it.host == "api.nexusscanlation.com" }

    override fun Headers.Builder.configureHeaders(): Headers.Builder = add("Accept-Language", "es-419,es;q=0.9,es-ES;q=0.8")

    private val apiHeaders: Headers
        get() = headers.newBuilder()
            .add("Accept", "application/json, text/plain, */*")
            .build()

    // ======================= Manga URLs ===================================

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/series/${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String {
        val (seriesSlug, chapterSlug) = chapter.url.split('/', limit = 2)
        return "$baseUrl/series/$seriesSlug/chapter/$chapterSlug"
    }

    // ======================= Popular ======================================

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = apiBaseUrl.toHttpUrl().newBuilder()
            .addPathSegment("catalog")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("orden", "popular")
            .build()

        val root = client.get(url, apiHeaders, Fetch.XHR).parseAs<CatalogResponseDto>()
        return MangasPage(root.data.orEmpty().mapNotNull(::catalogToManga), root.meta?.hasNext ?: false)
    }

    // ======================= Latest =======================================

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = apiBaseUrl.toHttpUrl().newBuilder()
            .addPathSegment("public")
            .addPathSegment("landing")
            .addQueryParameter("page", page.toString())
            .build()

        val root = client.get(url, apiHeaders, Fetch.XHR).parseAs<LandingResponseDto>()
        val mangaList = root.latestUpdates.orEmpty()
            .distinctBy { it.serieSlug }
            .mapNotNull(::landingToManga)
        return MangasPage(mangaList, false)
    }

    // ======================= Search =======================================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val url = apiBaseUrl.toHttpUrl().newBuilder()
                .addPathSegment("catalog")
                .addPathSegment("search")
                .addQueryParameter("q", query)
                .addQueryParameter("page", page.toString())
                .build()
            val root = client.get(url, apiHeaders, Fetch.XHR).parseAs<CatalogResponseDto>()
            return MangasPage(root.data.orEmpty().mapNotNull(::catalogToManga), root.meta?.hasNext ?: false)
        }

        val urlBuilder = apiBaseUrl.toHttpUrl().newBuilder()
            .addPathSegment("catalog")
            .addQueryParameter("page", page.toString())

        filters.forEach { filter ->
            when (filter) {
                is SortFilter -> {
                    urlBuilder.addQueryParameter("orden", filter.selectedValue())
                }
                is StatusFilter -> {
                    filter.selectedValue().takeIf { it.isNotBlank() }?.let {
                        urlBuilder.addQueryParameter("estado", it)
                    }
                }
                is TypeFilter -> {
                    filter.selectedValue().takeIf { it.isNotBlank() }?.let {
                        urlBuilder.addQueryParameter("tipo", it)
                    }
                }
                is GenreFilter -> {
                    filter.selectedValue().takeIf { it.isNotBlank() }?.let {
                        urlBuilder.addQueryParameter("genero", it)
                    }
                }
                else -> {}
            }
        }

        val root = client.get(urlBuilder.build(), apiHeaders, Fetch.XHR).parseAs<CatalogResponseDto>()
        return MangasPage(root.data.orEmpty().mapNotNull(::catalogToManga), root.meta?.hasNext ?: false)
    }

    // ============================== Filters ===============================

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiBaseUrl/catalog/genres?has_series=true", apiHeaders, Fetch.XHR).parseAs()

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = mutableListOf<Filter<*>>(
            SortFilter(),
            StatusFilter(),
            TypeFilter(),
        )

        val genres = data?.parseAs<GenresResponseDto>()?.data.orEmpty()
            .map { it.nombre to it.slug }

        if (genres.isNotEmpty()) {
            filters.add(GenreFilter(listOf("Todos" to "") + genres))
        }

        return FilterList(filters)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val currentHost = baseUrl.toHttpUrl().host
        if (url.host.removePrefix("www.") != currentHost) return null

        val segments = url.pathSegments
        if (segments.size < 2 || segments[0] != "series") return null
        val slug = segments[1].takeIf { it.isNotBlank() } ?: return null

        val apiUrl = "$apiBaseUrl/series/$slug".toHttpUrl()
        val payload = client.get(apiUrl, apiHeaders, Fetch.XHR).parseAs<SeriesPayloadDto>()
        return seriesToManga(payload.serie)
    }

    // ======================= Details and Chapters =========================

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val url = "$apiBaseUrl/series/${manga.url}".toHttpUrl()
        val payload = client.get(url, apiHeaders, Fetch.XHR).parseAs<SeriesPayloadDto>()

        val series = seriesToManga(payload.serie)
        val seriesSlug = payload.serie.slug
        val chapterList = payload.capitulos.orEmpty().map { chapterToModel(seriesSlug, it) }

        return SMangaUpdate(series, chapterList)
    }

    // ======================= Pages ========================================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (seriesSlug, chapterSlug) = chapter.url.split('/', limit = 2)

        val url = apiBaseUrl.toHttpUrl().newBuilder()
            .addPathSegment("series")
            .addPathSegment(seriesSlug)
            .addPathSegment("capitulos")
            .addPathSegment(chapterSlug)
            .build()

        // Scramble seeds and page keys are only handed out when the reader sends a public key.
        val ecies = Ecies()
        val chapterPagesDto = fetchChapterPages(url, ecies.publicKey)

        val keys = chapterPagesDto.r?.let { ecies.unwrap(it, chapterPagesDto.id) }

        return chapterPagesDto.paginas.mapIndexed { index, page ->
            Page(index, imageUrl = page.url + page.scrambleFragment(keys))
        }
    }

    private suspend fun fetchChapterPages(url: HttpUrl, publicKey: String): ChapterPagesDto {
        val pass = captchaPass
        val response = client.get(url, chapterHeaders(publicKey, pass), Fetch.XHR, ensureSuccess = false)
        if (response.isSuccessful) return response.parseAs<ChapterPagesWrapperDto>().data
        if (response.code != 403) {
            response.close()
            throw HttpException(response.code)
        }

        // The server explains a refused chapter in the body of a 403
        val error = response.parseAs<ErrorDto>()
        if (!error.captchaRequired) throw Exception(error.message)

        val renewedPass = renewCaptchaPass(rejected = pass)
        return client.get(url, chapterHeaders(publicKey, renewedPass), Fetch.XHR).parseAs<ChapterPagesWrapperDto>().data
    }

    private fun chapterHeaders(publicKey: String, captchaPass: String?): Headers = headersBuilder()
        .set("Accept", "application/json, text/plain, */*")
        .set("X-Rs", publicKey)
        .apply { if (captchaPass != null) set("X-Captcha-Pass", captchaPass) }
        .build()

    @Volatile
    private var captchaPass: String? = null
    private val captchaMutex = Mutex()

    // One pass opens every chapter until the server rejects it
    private suspend fun renewCaptchaPass(rejected: String?): String = captchaMutex.withLock {
        captchaPass?.takeIf { it != rejected }?.let { return it }

        val body = CaptchaVerifyRequest(getTurnstileToken(baseUrl, TURNSTILE_SITE_KEY)).toJsonRequestBody()
        client.post("$apiBaseUrl/captcha/verify", apiHeaders, Fetch.XHR, body)
            .parseAs<CaptchaVerifyResponse>()
            .captchaPass
            .also { captchaPass = it }
    }

    // `#scramble=<cols>,<rows>,<seed>,<version>,<pageKey>`; empty for unprotected pages.
    private fun PageEntryDto.scrambleFragment(keys: UnwrappedKeysDto?): String {
        val scramble = scrambledData
        val pageKey = keys?.k?.get(orden.toString())
        if (scramble == null && encryption == null) return ""

        val seed = keys?.s?.get(orden.toString())
        if ((scramble != null && seed == null) || (encryption != null && pageKey == null)) {
            throw Exception("Faltan las claves de las páginas")
        }
        return "#scramble=${scramble?.columns ?: 0},${scramble?.rows ?: 0},${seed ?: 0},${scramble?.version ?: 1},${pageKey.orEmpty()}"
    }

    // ======================= Helpers =======================================

    private fun catalogToManga(item: CatalogEntryDto): SManga? {
        if (item.slug.isBlank() || item.titulo.isBlank() || item.tipo == NOVEL_TYPE) return null
        return SManga.create().apply {
            url = item.slug
            title = item.titulo
            thumbnailUrl = resolveCoverUrl(item.portadaUrl, item.id)
        }
    }

    private fun landingToManga(item: LandingUpdateDto): SManga? {
        if (item.serieSlug.isBlank() || item.serieTitulo.isBlank() || item.tipo == NOVEL_TYPE) return null
        return SManga.create().apply {
            url = item.serieSlug
            title = item.serieTitulo
            thumbnailUrl = resolveCoverUrl(item.portadaUrl, item.serieId)
        }
    }

    private fun chapterToModel(seriesSlug: String, chapter: ChapterEntryDto): SChapter {
        val chapterNumber = chapter.numero.toString().removeSuffix(".0")

        val chapterName = buildString {
            if (chapter.esPremium) {
                append("🔒 ")
            }

            append("Capítulo $chapterNumber")

            chapter.titulo
                ?.takeIf { it.isNotBlank() }
                ?.let { title ->
                    append(" - $title")
                }
        }

        return SChapter.create().apply {
            url = "$seriesSlug/${chapter.slug}"
            name = chapterName
            this.chapterNumber = chapter.numero
            dateUpload = Instant.tryParse(chapter.publishedAt)
        }
    }

    private fun seriesToManga(series: SeriesDto): SManga = SManga.create().apply {
        url = series.slug
        title = series.titulo
        thumbnailUrl = resolveCoverUrl(series.portadaUrl, series.id)
        description = series.descripcion
        genres = series.generos
            ?.mapNotNull { it.nombre.takeIf { name -> name.isNotBlank() } }.orEmpty()

        status = when (series.estado.lowercase(Locale.ROOT)) {
            "en_emision" -> SManga.Status.ONGOING
            "finalizado" -> SManga.Status.COMPLETED
            "pausado" -> SManga.Status.ON_HIATUS
            "cancelado" -> SManga.Status.CANCELLED
            "proximamente" -> SManga.Status.UPCOMING
            else -> SManga.Status.UNKNOWN
        }

        val credits = series.autores.orEmpty().mapNotNull { credit ->
            credit.nombre.takeIf { it.isNotBlank() }?.trim()?.let { it to credit.rol?.lowercase(Locale.ROOT) }
        }

        author = credits
            .filter { (_, role) -> role != "artista" }
            .map { (name) -> name }
            .distinct()
            .joinToString()
            .ifBlank { null }

        artist = credits
            .filter { (_, role) -> role == "artista" || role == "ambos" }
            .map { (name) -> name }
            .distinct()
            .joinToString()
            .ifBlank { null }
        initialized = true
    }

    private fun resolveCoverUrl(rawUrl: String?, seriesId: String?): String? {
        // Use CDN url to prevent DDoS autobans from their WAF
        if (!seriesId.isNullOrBlank()) {
            return "https://cdn.nexusscanlation.com/series/$seriesId/portada.jpg"
        }
        return rawUrl.takeIf { !it.isNullOrBlank() }
    }
}
