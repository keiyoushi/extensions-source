package eu.kanade.tachiyomi.extension.pt.randomscan

import android.util.Base64
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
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
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import java.io.IOException

// Geo-blocked: the site only serves Brazilian IPs
@Source
abstract class LuraToon :
    KeiSource(),
    ConfigurableSource {
    override val altTitlesHeading = "Alternativo"

    private val preferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(::pageInterceptor)
        addInterceptor(::errorInterceptor)
        rateLimit(3)
    }

    override suspend fun getPopularMangaList(page: Int) = getCatalogue {
        addQueryParameter("order", "rank")
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = apiUrl.newBuilder()
            .addPathSegments("main/")
            .apply { if (page > 1) addQueryParameter("part", "${page - 1}") }
            .build()
        val mangas = client.get(url, Fetch.XHR).parseAs<MainPage>().latest
        return MangasPage(mangas.toSMangaList(), page == 1)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isEmpty()) {
            return getCatalogue { filters.filterIsInstance<QueryFilter>().forEach { it.addTo(this) } }
        }

        val url = apiUrl.newBuilder()
            .addPathSegment("autocomplete")
            .addPathSegment(query)
            .addPathSegment("")
            .build()
        val mangas = client.get(url, Fetch.XHR).parseAs<SearchResponse>().obras
        return MangasPage(mangas.toSMangaList(), false)
    }

    private suspend fun getCatalogue(params: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = apiUrl.newBuilder()
            .addPathSegments("obras/")
            .apply(params)
            .build()
        val mangas = client.get(url, Fetch.XHR).parseAs<SearchResponse>().obras
        return MangasPage(mangas.toSMangaList(), false)
    }

    private fun List<MangaDto>.toSMangaList(): List<SManga> {
        val hideAdult = preferences.getBoolean(HIDE_ADULT_PREF, true)
        return filterNot { hideAdult && it.isAdult }.map { it.toSManga(baseUrl) }
    }

    override val supportRelatedMangasBySearch = true

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val slug = url.pathSegments.first().takeIf { it.isNotEmpty() && it !in SITE_PATHS } ?: return null
        return getMangaDetail(slug).toSManga(baseUrl, slug).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.url.trim('/')
        val detail = getMangaDetail(slug)
        return SMangaUpdate(
            detail.toSManga(baseUrl, slug),
            detail.caps.sortedByDescending { it.num }.map { it.toSChapter(slug) },
        )
    }

    private suspend fun getMangaDetail(slug: String): MangaDetail {
        val url = apiUrl.newBuilder()
            .addPathSegment("obra")
            .addPathSegment(slug)
            .addPathSegment("")
            .build()
        val response = client.get(url, Fetch.XHR, ensureSuccess = false)
        if (response.code == 404) {
            response.close()
            error(MIGRATE)
        }
        return response.parseAs()
    }

    override fun getChapterUrl(chapter: SChapter): String = chapterPageUrl(chapter.mangaSlug, chapter.url)

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val mangaSlug = chapter.mangaSlug
        val response = client.get(
            chapterInfoUrl(mangaSlug, chapter.url),
            Fetch.XHR.from(getChapterUrl(chapter)),
            cacheControl = CacheControl.FORCE_NETWORK,
        )
        val token = response.header("token")!!.readerToken()
        val info = response.decryptChapterInfo(chapter.url + mangaSlug + token.userId).parseAs<ChapterInfo>()

        return List(info.files) { index ->
            val imageUrl = baseUrl.toHttpUrl().newBuilder()
                .addPathSegment("download")
                .addPathSegment(info.obra.id.toString())
                .addPathSegment(token.chapter)
                .addPathSegment(index.toString())
                .addPathSegment("")
                .addQueryParameter("api", "2")
                .fragment("${token.userId}/$mangaSlug/${chapter.url}")
                .build()
            Page(index, imageUrl = imageUrl.toString())
        }
    }

    override fun getImageRequest(page: Page): Request {
        val reader = page.imageUrl!!.toHttpUrl().readerPage()
        return super.getImageRequest(page).newBuilder()
            .fetch(Fetch.XHR.from(chapterPageUrl(reader.mangaSlug, reader.chapterSlug)))
            .build()
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = HIDE_ADULT_PREF
            title = "Ocultar obras adultas"
            setDefaultValue(true)
        }.let(screen::addPreference)
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        SortFilter(),
        StatusFilter(),
        GenreFilter(),
    )

    private val SChapter.mangaSlug get() = memo["mangaSlug"]?.string ?: error(REFRESH)

    private val apiUrl get() = baseUrl.toHttpUrl().newBuilder().addPathSegment("api").build()

    private fun chapterPageUrl(mangaSlug: String, chapterSlug: String) = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment(mangaSlug)
        .addPathSegment(chapterSlug)
        .addPathSegment("")
        .build()
        .toString()

    private fun chapterInfoUrl(mangaSlug: String, chapterSlug: String) = apiUrl.newBuilder()
        .addPathSegment("484d2a13")
        .addPathSegment(mangaSlug)
        .addPathSegment(chapterSlug)
        .addPathSegment("")
        .build()

    private fun String.readerToken(): ReaderToken = Base64.decode(split('.')[1], Base64.URL_SAFE).decodeToString().parseAs()

    private class ReaderPage(val userId: String, val mangaSlug: String, val chapterSlug: String, val obraId: String, val index: Int)

    private fun HttpUrl.readerPage(): ReaderPage {
        val parts = fragment?.split('/', limit = 3)?.takeIf { it.size == 3 } ?: throw IOException(CLEAR_CACHE)
        return ReaderPage(parts[0], parts[1], parts[2], pathSegments[1], pathSegments[3].toInt())
    }

    // Pages download one at a time, as on the site. Page 0 takes a token from a fresh chapter info call and answers
    // with the cookie the other pages need: 403 without one, 404 when it lacks the chapter.
    private val pageLock = Any()

    private fun pageInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.pathSegments.first() != "download") return chain.proceed(request)

        val page = request.url.readerPage()
        val response = synchronized(pageLock) {
            val download = if (page.index == 0) {
                chain.proceedWithToken(request, page)
            } else {
                val attempt = chain.proceed(request)
                if (attempt.code == 403 || attempt.code == 404) {
                    attempt.close()
                    val firstPage = request.newBuilder().url(request.url.newBuilder().setPathSegment(3, "0").build()).build()
                    chain.proceedWithToken(firstPage, page).close()
                    chain.proceed(request)
                } else {
                    attempt
                }
            }
            if (!download.isSuccessful) return download
            val body = download.body.use { Buffer().apply { writeAll(it.source()) } }
            download.newBuilder().body(body.asResponseBody(download.body.contentType())).build()
        }
        return response.decodePage(page.obraId + page.chapterSlug + page.userId)
    }

    private fun Interceptor.Chain.proceedWithToken(request: Request, page: ReaderPage): Response {
        val infoRequest = request.newBuilder()
            .url(chapterInfoUrl(page.mangaSlug, page.chapterSlug))
            .cacheControl(CacheControl.FORCE_NETWORK)
            .build()
        val token = proceed(infoRequest).use { it.header("token") } ?: throw IOException(REFRESH)
        return proceed(
            request.newBuilder()
                .header("Token", token)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .build(),
        )
    }

    private fun errorInterceptor(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        val message = when {
            "login" in response.request.url.pathSegments -> LOGIN
            response.code == 402 -> VIP
            response.code == 429 -> RATE_LIMITED
            else -> return response
        }
        response.close()
        throw IOException(message)
    }

    companion object {
        private const val LOGIN = "Faça o login na WebView para acessar o conteúdo"
        private const val MIGRATE = "Obra não encontrada. Tente migrar a obra"
        private const val RATE_LIMITED = "A Lura Toon bloqueou seu acesso. Aguarde 1 minuto e tente novamente."
        private const val VIP = "Assine o VIP para acessar"
        private const val REFRESH = "Atualize a lista de capítulos"
        private const val CLEAR_CACHE = "Limpe o cache de capítulos nas configurações avançadas"
        private const val HIDE_ADULT_PREF = "hide_adult"
        private val SITE_PATHS = setOf("todas-as-obras", "salvos", "config", "accounts", "login", "vip", "api", "media", "static", "download")
    }
}
