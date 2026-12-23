package eu.kanade.tachiyomi.extension.es.nexusscanlation

import eu.kanade.tachiyomi.network.HttpException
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
import keiyoushi.utils.firstInstance
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import kotlin.time.Duration.Companion.seconds

@Source
abstract class Nexusscanlation : KeiSource() {
    private val siteHost get() = baseUrl.toHttpUrl().host
    private val apiHost get() = "api.$siteHost"
    private val apiUrl get() = "https://$apiHost/api/v1"

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(ImageInterceptor())
        // The server suspends an IP that opens more than 25 chapters in 5 minutes: at most 24, each waiting under 2 minutes
        .rateLimit(8, 105.seconds) { it.host == apiHost && "capitulos" in it.pathSegments }
        .rateLimit(3) { it.host == apiHost }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/series/${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String {
        val (seriesSlug, chapterSlug) = chapter.url.split('/')
        return "$baseUrl/series/$seriesSlug/chapter/$chapterSlug"
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getCatalog(page) {
        addQueryParameter("orden", "popular")
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val updates = client.get("$apiUrl/public/landing", Fetch.XHR).parseAs<LandingResponseDto>().latestUpdates
        return MangasPage(updates.filterNot { it.isNovel }.distinctBy { it.serieSlug }.map { it.toSManga() }, false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            return getCatalog(page, "catalog/search") { addQueryParameter("q", query) }
        }

        return getCatalog(page) {
            filters.filterIsInstance<SelectFilter>().forEach { filter ->
                filter.selectedValue?.let { addQueryParameter(filter.parameter, it) }
            }
            val author = filters.firstInstance<AuthorFilter>().state.trim()
            if (author.isNotEmpty()) addQueryParameter("autor", author)
        }
    }

    private suspend fun getCatalog(page: Int, path: String = "catalog", parameters: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$apiUrl/$path".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .apply(parameters)
            .build()
        val catalog = client.get(url, Fetch.XHR).parseAs<CatalogResponseDto>()
        return MangasPage(catalog.data.filterNot { it.isNovel }.map { it.toSManga() }, catalog.meta.hasNext)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != siteHost) return null

        val segments = url.pathSegments
        if (segments.size < 2 || segments[0] != "series") return null

        return getSeries(segments[1]).serie.takeUnless { it.isNovel }?.toSManga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val series = getSeries(manga.url)
        return SMangaUpdate(series.serie.toSManga(), series.toSChapterList())
    }

    private suspend fun getSeries(slug: String): SeriesPayloadDto = client.get("$apiUrl/series/$slug", Fetch.XHR).parseAs()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (seriesSlug, chapterSlug) = chapter.url.split('/')
        val ecies = Ecies()
        val pages = getChapterPages("$apiUrl/series/$seriesSlug/capitulos/$chapterSlug", ecies.publicKey)

        val keys = pages.wrappedKeys?.let { ecies.unwrap(it, pages.id) }
        return pages.paginas.mapIndexed { index, page -> Page(index, imageUrl = page.imageUrl(keys)) }
    }

    private suspend fun getChapterPages(url: String, publicKey: String): ChapterPagesDto {
        val pass = captchaPass
        val response = client.get(url, chapterHeaders(publicKey, pass), Fetch.XHR, ensureSuccess = false)
        if (response.isSuccessful) return response.parseAs<DataDto<ChapterPagesDto>>().data
        if (response.code != 403) {
            response.close()
            throw HttpException(response.code)
        }

        // The server explains a refused chapter in the body of a 403
        val error = response.parseAs<ErrorDto>()
        if (!error.captchaRequired) throw Exception(error.message)

        val renewedPass = renewCaptchaPass(rejected = pass)
        return client.get(url, chapterHeaders(publicKey, renewedPass), Fetch.XHR).parseAs<DataDto<ChapterPagesDto>>().data
    }

    private fun chapterHeaders(publicKey: String, captchaPass: String?): Headers = headersBuilder()
        .set("X-Rs", publicKey)
        .apply { if (captchaPass != null) set("X-Captcha-Pass", captchaPass) }
        .build()

    @Volatile
    private var captchaPass: String? = null
    private val captchaMutex = Mutex()

    // One pass opens every chapter until the server rejects it
    private suspend fun renewCaptchaPass(rejected: String?): String = captchaMutex.withLock {
        captchaPass?.takeIf { it != rejected }?.let { return it }

        val body = CaptchaVerifyRequestDto(getTurnstileToken(baseUrl, TURNSTILE_SITE_KEY)).toJsonRequestBody()
        client.post("$apiUrl/captcha/verify", Fetch.XHR, body = body).parseAs<CaptchaVerifyResponseDto>().captchaPass
            .also { captchaPass = it }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiUrl/catalog/genres?has_series=true", Fetch.XHR).parseAs()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<DataDto<List<GenreDto>>>()?.data?.map { it.nombre to it.slug }
        return FilterList(
            listOfNotNull(SortFilter(), StatusFilter(), TypeFilter(), RatingFilter(), AuthorFilter(), genres?.let(::GenreFilter)),
        )
    }
}

private const val TURNSTILE_SITE_KEY = "0x4AAAAAAC_eUdPLSlqjnfSJ"
