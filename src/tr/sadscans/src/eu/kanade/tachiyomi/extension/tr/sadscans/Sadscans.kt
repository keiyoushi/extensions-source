package eu.kanade.tachiyomi.extension.tr.sadscans

import android.webkit.WebView
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.webviewpatch.webViewPatches
import keiyoushi.network.setMobileUserAgent
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.applicationContext
import keiyoushi.utils.firstInstance
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException

@Source
abstract class Sadscans : KeiSource() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val webViewPatches = webViewPatches(applicationContext) {
        stripRequestedWith()
        nativeWebApis()
    }

    init {
        // Readies the app's WebView for the site, as soon as the source loads
        scope.launch { runCatching { webViewPatches.await() } }
    }

    // With the version of the installed WebView
    override fun Headers.Builder.configureHeaders(): Headers.Builder {
        val version = WebView.getCurrentWebViewPackage()?.versionName?.substringBefore('.') ?: return this
        return setMobileUserAgent().set("User-Agent", get("User-Agent")!!.replace(CHROME_REGEX, "Chrome/$version"))
    }

    private val siteHost get() = baseUrl.toHttpUrl().host

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::siteImage)

    private var session: SiteSession? = null

    // Only one page of the site is open at a time, first at the address it is needed for
    @Synchronized
    private fun session(path: String): SiteSession = session?.takeUnless { it.isClosed }
        ?: SiteSession(scope, baseUrl, headers["User-Agent"]!!, webViewPatches, path).also { session = it }

    private suspend inline fun <reified T> query(path: String, name: String, noinline input: JsonObjectBuilder.() -> Unit): T = session(path).query(path, name, input).parseAs()

    override suspend fun getPopularMangaList(page: Int): MangasPage = seriesList(page) { put("sortBy", "views") }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val latest = query<LatestDto>("/", "getLatestChapters") {
            put("page", page)
            put("limit", LATEST_SIZE)
        }
        return MangasPage(latest.toSMangas(baseUrl), latest.hasNextPage)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = seriesList(page) {
        // Escaped as the site's own search box does
        if (query.isNotBlank()) put("search", query.trim().replace("'", "&#039;"))
        filters.firstInstance<TypeFilter>().toValue()?.let { put("type", it) }
        filters.firstInstance<StatusFilter>().toValue()?.let { put("status", it) }
        put("sortBy", filters.firstInstance<SortFilter>().toValue())
        val genres = filters.firstInstance<GenreFilter>().toIds()
        if (genres.isNotEmpty()) putJsonArray("turIds") { genres.forEach(::add) }
    }

    override fun getFilterList(data: JsonElement?) = FilterList(SortFilter(), TypeFilter(), StatusFilter(), GenreFilter())

    private suspend fun seriesList(page: Int, search: JsonObjectBuilder.() -> Unit): MangasPage {
        val series = query<List<SeriesDto>>(SERIES_PATH, "getSeries") {
            search()
            put("page", page)
            put("limit", SERIES_SIZE)
        }
        return MangasPage(series.map { it.toSManga(baseUrl) }, series.size == SERIES_SIZE)
    }

    private val SManga.slug get() = url.substringAfterLast('/')

    private val SManga.path get() = "$SERIES_PATH/$slug"

    private val SChapter.path get() = memo.getString("path")

    override fun getMangaUrl(manga: SManga): String = "$baseUrl${manga.path}"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl${chapter.path}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != siteHost || url.pathSegments[0] !in listOf("seriler", "reader")) return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val first = seriesPage(manga, 1)
        val genres = if (fetchDetails) query<List<GenreDto>>(manga.path, "getSeriesTurler") { put("seriesId", first.series.id) } else emptyList()
        return SMangaUpdate(
            if (fetchDetails) first.series.toSManga(baseUrl, genres) else manga,
        ) { if (fetchChapters) allChapters(manga, first, chapters) else chapters }
    }

    private suspend fun seriesPage(manga: SManga, page: Int): SeriesPageDto = query(manga.path, "getSeriesData") {
        put("sef", manga.slug)
        put("page", page)
        put("limit", CHAPTERS_SIZE)
        put("orderBy", "desc")
    }

    // The site only gives a few chapters at a time, so this stops once the older ones are known
    private suspend fun allChapters(manga: SManga, first: SeriesPageDto, known: List<SChapter>): List<SChapter> {
        val chapters = known.associateByTo(mutableMapOf()) { it.url }
        val updated = mutableSetOf<String>()
        fun add(page: SeriesPageDto) = page.toSChapters(baseUrl).forEach {
            chapters[it.url] = it
            updated += it.url
        }
        add(first)
        for (page in 2..first.pagination.totalPages) {
            if (chapters.size == first.pagination.total) break
            add(seriesPage(manga, page))
        }
        if (chapters.size != first.pagination.total) chapters.keys.retainAll(updated)
        return chapters.values.sortedByDescending { it.number }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = List(session(chapter.path).pageCount(chapter.path)) {
        Page(it, imageUrl = "http://$PAGE_HOST${chapter.path}#${it + 1}")
    }

    // Only the site's own pages get its images
    private fun siteImage(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val path = request.url.encodedPath
        val image = try {
            runBlocking {
                when (request.url.host) {
                    PAGE_HOST -> session(path).page(path, request.url.fragment!!.toInt())
                    siteHost -> session(SERIES_PATH).image(chain.call())
                    else -> null
                }
            }
        } catch (e: Exception) {
            // An interceptor may only throw IOException
            throw e as? IOException ?: IOException(e)
        } ?: return chain.proceed(request)
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(image.toResponseBody())
            .build()
    }

    companion object {
        private const val SERIES_PATH = "/seriler"

        private const val SERIES_SIZE = 15

        private const val LATEST_SIZE = 12

        private const val CHAPTERS_SIZE = 10

        private const val PAGE_HOST = "sadscans.pages"

        private val CHROME_REGEX = Regex("""Chrome/\d+""")
    }
}
