@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.id.Luvyaa

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.CacheControl
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import kotlin.time.Duration.Companion.minutes

@Source
abstract class Luvyaa :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy {
        if (contains(PREF_HIDE_LOCKED_OLD)) edit().remove(PREF_HIDE_LOCKED_OLD).apply()
    }

    override fun OkHttpClient.Builder.configureClient() = cookieJar(VisitorlessCookieJar(network.client.cookieJar))
        .addInterceptor(ImageInterceptor { getImageUrls(it, refreshClient) })
        // The site asks for a Turnstile after 30 page lists in a minute
        .rateLimit(20, 1.minutes) { it.encodedPath.endsWith("/images") }

    // Expired images hold the host's request slots while their new links load
    private val refreshClient by lazy { client.newBuilder().dispatcher(Dispatcher()).build() }

    private val apiUrl get() = "$baseUrl/api/v1"

    // luvyaa.co redirects to the current domain, which answers the lookup with a Cloudflare challenge
    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> {
        val hub = HUB_URL.toHttpUrl()
        val current = client.redirectTarget(hub)!!
        return if (current.topPrivateDomain() == hub.topPrivateDomain()) listOf(current.toString()) else emptyList()
    }

    override suspend fun getPopularMangaList(page: Int) = getMangaList(page) { addQueryParameter("sort", "popular") }

    override suspend fun getLatestMangaList(page: Int) = getMangaList(page) { addQueryParameter("sort", "latest") }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getMangaList(page) {
        if (query.isNotEmpty()) addQueryParameter("search", query)
        filters.filterIsInstance<UrlFilter>().forEach { it.addTo(this) }
    }

    private suspend fun getMangaList(page: Int, parameters: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$apiUrl/comics".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", "40")
            .apply(parameters)
            .build()
        val result = client.get(url, Fetch.XHR).parseAs<ComicListDto>()
        val siteUrl = baseUrl.toHttpUrl()
        return MangasPage(
            result.data.map { it.toSManga(siteUrl) },
            page < result.pagination.totalPages.coerceAtMost(MAX_PAGE),
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val site = baseUrl.toHttpUrl()
        if (url.topPrivateDomain() != site.topPrivateDomain()) return null
        val page = url.newBuilder().scheme(site.scheme).host(site.host).fragment(null).build()
        val target = if (page.isSitePage()) page else client.redirectTarget(page) ?: return null
        val comicId = when {
            !target.isSitePage() -> return null
            target.pathSegments[0] == "komik" -> target.pathSegments[1]
            else -> client.get(target, Fetch.DOCUMENT).asJsoup()
                .selectFirst("[data-comic-public-id]")!!.attr("data-comic-public-id")
        }
        return getComic(comicId).toSManga(site).apply { initialized = true }
    }

    private fun HttpUrl.isSitePage() = pathSegments[0] in listOf("komik", "baca") && !pathSegments.getOrNull(1).isNullOrEmpty()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val comicId = currentId(manga.comicId)
        val comic = getComic(comicId)
        val showLocked = preferences.getBoolean(PREF_SHOW_LOCKED, false)
        return SMangaUpdate(
            comic.toSManga(baseUrl.toHttpUrl()).apply {
                url = manga.url
                memo = buildJsonObject { put("id", comicId) }
            },
            comic.chapters!!.map { it.toSChapter() }
                .filter { showLocked || it.contentAccess == SChapter.ContentAccess.Open },
        )
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select("section[aria-labelledby=rail-related-comics-heading] a[href^=/komik/]:has(img)")
        .map { link ->
            val cover = link.selectFirst("img")!!
            SManga(
                url = link.absUrl("href").toHttpUrl().pathSegments[1],
                title = cover.attrOrNull("alt")!!,
                thumbnailUrl = cover.absUrl("src"),
            )
        }

    private suspend fun getComic(id: String) = client.get("$apiUrl/comics/$id", Fetch.XHR).parseAs<DataDto<ComicDto>>().data

    override fun getMangaUrl(manga: SManga) = getSiteUrl("komik", manga.comicId)

    override fun getChapterUrl(chapter: SChapter) = getSiteUrl("baca", chapter.url)

    private fun getSiteUrl(route: String, url: String) = if (url.startsWith("/")) baseUrl + url else "$baseUrl/$route/$url"

    private val SManga.comicId get() = memo.getStringOrNull("id") ?: url

    // Entries from before v7 store the old path, which the site redirects to the new id
    private suspend fun currentId(url: String) = if (url.startsWith("/")) {
        val target = client.redirectTarget((baseUrl + url).toHttpUrl()) ?: error("Tidak ditemukan di situs")
        target.pathSegments[1]
    } else {
        url
    }

    private suspend fun OkHttpClient.redirectTarget(url: HttpUrl) = newBuilder().followRedirects(false).build()
        .get(url, Fetch.DOCUMENT, ensureSuccess = false)
        .use { response ->
            if (response.code >= 400 && response.code != 404) throw HttpException(response.code)
            response.header("Location")?.let(url::resolve)
        }

    override suspend fun getPageList(chapter: SChapter) = getImageUrls(currentId(chapter.url), client).mapIndexed { index, url ->
        Page(index, imageUrl = url.toString())
    }

    private suspend fun getImageUrls(chapterId: String, client: OkHttpClient): List<HttpUrl> {
        val url = "$apiUrl/chapters/$chapterId/images"
        val fetch = Fetch.XHR.from(getSiteUrl("baca", chapterId))
        var response = client.get(url, fetch, CacheControl.FORCE_NETWORK, ensureSuccess = false)
        if (!response.isSuccessful) {
            if (response.code != 403) {
                response.close()
                throw HttpException(response.code)
            }
            val apiError = response.parseAs<ErrorResponseDto>().error
            if (apiError.code == "LOCKED_CHAPTER") return emptyList()
            val siteKey = apiError.details?.turnstileSiteKey ?: error(apiError.message)
            val tokenHeaders = headersBuilder().set("cf-turnstile-response", getTurnstileToken("$baseUrl/", siteKey)).build()
            response = client.get(url, tokenHeaders, fetch, CacheControl.FORCE_NETWORK)
        }
        val siteUrl = baseUrl.toHttpUrl()
        return response.parseAs<DataDto<ImageListDto>>().data.images.map { it.toUrl(siteUrl, chapterId) }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData() = client.get("$apiUrl/genres", Fetch.XHR).parseAs<DataDto<List<GenreDto>>>().data.toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOfNotNull(
            SortFilter(),
            TypeFilter(),
            StatusFilter(),
            OriginFilter(),
            AdultFilter(),
            AccessFilter(),
            AuthorFilter(),
            ArtistFilter(),
            data?.let { GenreModeFilter() },
            data?.let { GenreFilter(it.parseAs()) },
        ),
    )

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHOW_LOCKED
            title = "Tampilkan chapter terkunci"
            summary = "Chapter Early Access khusus member Premium"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        private const val HUB_URL = "https://luvyaa.co/"

        // The API refuses catalogue pages past this one
        private const val MAX_PAGE = 100

        private const val PREF_SHOW_LOCKED = "pref_show_locked_chapters"
        private const val PREF_HIDE_LOCKED_OLD = "pref_hide_locked_chapters"
    }
}

/** The app's cookies without the site's visitor id. */
private class VisitorlessCookieJar(private val jar: CookieJar) : CookieJar {
    override fun loadForRequest(url: HttpUrl) = jar.loadForRequest(url).filter { it.name != VISITOR_COOKIE }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = jar.saveFromResponse(url, cookies.filter { it.name != VISITOR_COOKIE })
}

private const val VISITOR_COOKIE = "__Host-vid"
