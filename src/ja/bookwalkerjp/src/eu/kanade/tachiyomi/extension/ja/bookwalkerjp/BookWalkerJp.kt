package eu.kanade.tachiyomi.extension.ja.bookwalkerjp

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.publus.PublusAuthHandler
import keiyoushi.lib.publus.PublusContent
import keiyoushi.lib.publus.PublusInterceptor
import keiyoushi.lib.publus.fetchPages
import keiyoushi.lib.publus.parseFragmentOrNull
import keiyoushi.network.DEFAULT_CACHE_CONTROL
import keiyoushi.network.Fetch
import keiyoushi.network.addCookie
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.WebViewTimeoutException
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.firstInstance
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import keiyoushi.utils.string
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

@Source
abstract class BookWalkerJp :
    KeiSource(),
    ConfigurableSource {
    private val preferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = apply {
        addCookie(listOf("holdBook-series" to "1", "safeSearch" to "111", "mySetting/showCoverR15" to "1"))
        addInterceptor(PublusInterceptor())
        addInterceptor(::loginInterceptor)
        addInterceptor(::coverFallbackInterceptor)
    }

    private fun loginInterceptor(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        val path = response.request.url.encodedPath
        if (response.code == 401 && path.startsWith("/prx/holdBooks-api/")) {
            throw IOException("ライブラリを表示するにはWebViewでログインしてください。")
        }
        if (path == "/app/03/login") {
            throw IOException("ログインの有効期限が切れました。WebViewで再度ログインしてください。")
        }
        return response
    }

    // Hi-res cover with the listing thumbnail in the fragment
    private fun coverFallbackInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val fallbackUrl = request.url.fragment
        if (response.isSuccessful || fallbackUrl.isNullOrEmpty() || !request.url.encodedPath.contains("/coverImage_")) {
            return response
        }
        response.close()
        return chain.proceed(
            Request.Builder()
                .url(fallbackUrl)
                .headers(request.headers)
                .cacheControl(DEFAULT_CACHE_CONTROL)
                .build(),
        )
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaCategory("rank", page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaCategory("release", page)

    private suspend fun getMangaCategory(order: String, page: Int): MangasPage {
        val url = "$baseUrl/category/$MANGA_CATEGORY/".toHttpUrl().newBuilder()
            .addQueryParameter("order", order)
            .addQueryParameter("np", "0")
            .addQueryParameter("page", page.toString())
            .build()
        return client.get(url, Fetch.DOCUMENT).asJsoup().toMangasPage()
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (filters.firstInstance<LibraryFilter>().state) return getLibrary(page)

        val search = filters.firstInstance<SearchFilter>()
        val url = "$baseUrl/search/".toHttpUrl().newBuilder()
            .addQueryParameter("word", query)
            .addQueryParameter("order", filters.firstInstance<SortFilter>().value)
            .addQueryParameter("wa", search.value)
            .apply { if (search.isBooks) addQueryParameter("qcat", MANGA_CATEGORY) }
            .addQueryParameter("np", "0")
            .addQueryParameter("page", page.toString())
            .build()
        // No results is a 404
        return client.get(url, Fetch.DOCUMENT, ensureSuccess = false).use { response ->
            if (response.code == 404) MangasPage(emptyList(), false) else response.asJsoup().toMangasPage()
        }
    }

    private suspend fun getLibrary(page: Int): MangasPage {
        val url = "$baseUrl/prx/holdBooks-api/hold-book-list/".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .build()
        val result = client.get(url, Fetch.XHR).parseAs<LibraryResponse>().holdBookList
        return MangasPage(result.entities.map { it.toSManga() }, page < result.totalPage)
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        Filter.Header("Note: Search and active filters are applied together (except library)"),
        SearchFilter(),
        SortFilter(),
        Filter.Header("Show your library (replaces all other filters)"),
        LibraryFilter(),
    )

    // Book cards and 話・連載 cards
    private fun Document.toMangasPage(): MangasPage {
        val mangas = select("$BOOK_ITEM_SELECTOR, .o-tile--series").map { card ->
            val link = card.selectFirst(".t-o-heading-book-title__link, .o-tile-ttl a")!!
            SManga.create().apply {
                title = link.text()
                thumbnailUrl = card.selectFirst(".t-o-thumbnail__img, .o-tile-book-img img")
                    ?.let { it.absUrl("data-lazy-src").ifEmpty { it.absUrl("data-original") } }
                    .getHiResCoverFromLegacyUrl()
                url = card.selectFirst("[data-series-id]")?.attrOrNull("data-series-id") ?: link.hrefId()
            }
        }
        return MangasPage(mangas, hasNextPage())
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val hideLocked = preferences.getBoolean(HIDE_LOCKED_PREF_KEY, false)
        val bookDetails = if (manga.url.isBookId()) getBookDetails(manga.url.removePrefix(BOOK_PREFIX)) else null
        val seriesId = bookDetails?.seriesId?.toString() ?: manga.url
        // Redirects to the series page for 話・連載 series
        val firstPage = client.get(seriesListUrl(seriesId, 1), Fetch.DOCUMENT).asJsoup()
        val episodes = firstPage.select(EPISODE_SELECTOR)

        return SMangaUpdate(
            manga = {
                if (fetchDetails) {
                    val firstUuid = episodes.firstOrNull()?.attr("data-book-uuid")
                        ?: firstPage.selectFirst(BOOK_ITEM_SELECTOR)!!.bookLink().attr("data-uuid")
                    (bookDetails ?: getBookDetails(firstUuid)).toSManga()
                } else {
                    manga
                }
            },
            chapters = {
                when {
                    !fetchChapters -> chapters
                    episodes.isNotEmpty() -> episodes.mapNotNull { it.toEpisodeChapter(hideLocked) }.reversed()
                    else -> getVolumeChapters(seriesId, hideLocked, firstPage)
                }
            },
        )
    }

    override fun getMangaUrl(manga: SManga): String {
        val seriesId = if (manga.url.isBookId()) runBlocking { getBookDetails(manga.url.removePrefix(BOOK_PREFIX)).seriesId.toString() } else manga.url
        return "$baseUrl/series/$seriesId/list/"
    }

    private suspend fun getBookDetails(uuid: String): DetailsResponse {
        val url = "https://member.$DOMAIN/api/books/updates".toHttpUrl().newBuilder()
            .addQueryParameter("fileType", "EPUB")
            .addQueryParameter(uuid, "0")
            .build()
        return client.get(url, Fetch.XHR).parseAs<List<DetailsResponse>>().first()
    }

    private suspend fun getVolumeChapters(seriesId: String, hideLocked: Boolean, firstPage: Document): List<SChapter> {
        val chapters = mutableListOf<SChapter>()
        var document = firstPage
        var page = 1
        while (true) {
            document.select(BOOK_ITEM_SELECTOR).mapNotNullTo(chapters) { it.toVolumeChapter(hideLocked) }
            if (!document.hasNextPage()) break
            document = client.get(seriesListUrl(seriesId, ++page), Fetch.DOCUMENT).asJsoup()
        }
        return chapters.reversed()
    }

    private fun seriesListUrl(seriesId: String, page: Int): HttpUrl = "$baseUrl/series/$seriesId/list/".toHttpUrl().newBuilder()
        .addQueryParameter("order", "title")
        .addQueryParameter("detail", "0")
        .addQueryParameter("page", page.toString())
        .build()

    private fun Element.toVolumeChapter(hideLocked: Boolean): SChapter? {
        val readButton = selectFirst(".t-c-read-button a, .t-c-read-free-button a")
        val trialButton = selectFirst(".t-c-read-trial-button a")
        if (hideLocked && readButton == null) return null
        val link = bookLink()
        val viewerUrl = (readButton ?: trialButton ?: link).absUrl("href")
        val preview = if (readButton == null && trialButton != null) "(Preview) " else ""
        return bookChapter(preview + link.text(), link.attr("data-uuid"), viewerUrl, locked = readButton == null)
    }

    private fun Element.toEpisodeChapter(hideLocked: Boolean): SChapter? {
        val free = attr("data-is-free") == "1"
        val rented = attr("data-is-now-rental") == "1"
        val unlocked = free || rented || attr("data-is-settled") == "1"
        if (hideLocked && !unlocked) return null
        val viewerUrl = when {
            rented -> attr("data-df-viewer-url")
            free -> absUrl("href")
            else -> attr("data-viewer-url")
        }
        return bookChapter(selectFirst(".o-ttsk-list-item__title")!!.text(), attr("data-book-uuid"), viewerUrl, locked = !unlocked)
    }

    private fun bookChapter(name: String, uuid: String, viewerUrl: String, locked: Boolean) = SChapter(
        url = uuid,
        name = name,
        contentAccess = if (locked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
        memo = buildJsonObject { put(VIEWER_URL, viewerUrl) },
    )

    private fun String.isBookId() = startsWith(BOOK_PREFIX)
    private fun Element.bookLink(): Element = selectFirst(".t-o-heading-book-title__link")!!

    // /series/<id>/ or /de<uuid>/
    private fun Element.hrefId(): String {
        val segments = absUrl("href").toHttpUrl().pathSegments
        return if (segments.first() == "series") segments[1] else segments.first()
    }

    private fun Document.hasNextPage(): Boolean = selectFirst("a.t-c-list-main-pagination__button.--next, a[data-action-label=次のページへ]:not(.o-pager-box-btn_hidden)") != null

    private fun HttpUrl.Builder.addSessionCookies(url: HttpUrl) = apply {
        val cookies = client.cookieJar.loadForRequest(url)
        for (name in listOf("u1", "u2")) {
            cookies.find { it.name == name }?.let { addQueryParameter(name, it.value) }
        }
    }

    private val publusAuth = PublusAuthHandler(AUTH_REFRESH_INTERVAL) { session ->
        val cUrl = session["cUrl"]!!.toHttpUrl()
        val refreshUrl = cUrl.newBuilder()
            .addQueryParameter("cid", session["cid"])
            .addQueryParameter("BID", "0")
            .addQueryParameter("cr", session["cr"])
            .addSessionCookies(cUrl)
            .build()
        client.get(refreshUrl, Fetch.XHR).parseAs<PublusContent>().authInfo?.toAuth(bid = "0")
    }

    override fun getChapterUrl(chapter: SChapter): String = chapter.memo[VIEWER_URL]?.string?.toBrowserViewerUrl(chapter.url)
        ?: throw Exception("チャプターリストを更新してください。")

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = client.get(getChapterUrl(chapter), Fetch.DOCUMENT, ensureSuccess = false).use { it.request.url }
        val cid = chapterUrl.queryParameter("cid") ?: throw Exception("試し読みがありません。この巻を購入してください。")
        chapterUrl.queryParameter("cty")?.toIntOrNull()?.let(::requireComic)

        val viewer = Viewer.of(chapterUrl.host)
        val isTrial = viewer == Viewer.TRIAL
        val cr = viewer.loaderUrl?.let { fetchCr(client.get(it, Fetch.SCRIPT).body.string(), chapterUrl.toString()) }
        val cApiUrl = viewer.cUrl.toHttpUrl().newBuilder()
            .addQueryParameter("cid", cid)
            .apply { if (!isTrial) addSessionCookies(chapterUrl).addQueryParameter("cr", cr) }
            .addQueryParameter("BID", "0")
            .build()

        val content = client.get(cApiUrl, Fetch.XHR).parseAs<PublusContent>()
        val contentUrl = content.url ?: throw Exception("WebViewでログインし、この巻を購入またはレンタルしてください。")
        requireComic(content.cty)

        val auth = content.authInfo?.toAuth(bid = "0", includeBookAuth = !isTrial)
        val session = if (auth != null && !isTrial) {
            publusAuth.store(cid, auth)
            buildMap<String, String> {
                put("cid", cid)
                put("cUrl", viewer.cUrl)
                cr?.let { put("cr", it) }
            }
        } else {
            null
        }
        return client.fetchPages(contentUrl, auth, session)
    }

    private fun requireComic(cty: Int?) {
        if (cty != 1 && cty != 2) throw Exception("小説には対応していません。")
    }

    private suspend fun fetchCr(scriptContent: String, viewerUrl: String): String? {
        val functionName = SCRIPT_REGEX.find(scriptContent)?.groupValues?.get(1) ?: return null
        return try {
            runWebView(timeout = 10.seconds) {
                blockImages = true
                onPageFinished {
                    evaluateJs(scriptContent) {
                        evaluateJs("$functionName()") { value ->
                            resolve(value.trim('"').takeIf { it != "null" && it.isNotBlank() })
                        }
                    }
                }
                loadData(viewerUrl, " ")
            }
        } catch (_: WebViewTimeoutException) {
            null
        }
    }

    override fun getImageRequest(page: Page): Request {
        val request = super.getImageRequest(page)
        val session = request.url.fragment?.parseFragmentOrNull()?.extra ?: return request
        val auth = runBlocking { publusAuth.currentAuth(session["cid"]!!, session) } ?: return request
        val url = auth.applyTo(request.url.newBuilder().query(null)).build()
        return request.newBuilder().url(url).build()
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = HIDE_LOCKED_PREF_KEY
            title = "Hide Locked Chapters"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    private enum class Viewer(subdomain: String, loaderPath: String?, cPath: String) {
        STANDARD("viewer", "/browserWebApi/03/getLoader", "/browserWebApi/c"),
        TRIAL("viewer-trial", null, "/trial-page/c"),
        RENTAL("viewer-df", "/browserWebApi4/04/getLoader", "/browserWebApi4/c"),
        ;

        val host = "$subdomain.$DOMAIN"
        val loaderUrl = loaderPath?.let { "https://$host$it" }
        val cUrl = "https://$host$cPath"

        companion object {
            fun of(host: String) = entries.find { it.host == host } ?: STANDARD
        }
    }

    companion object {
        // Normal (non-trial) auth data expires after 60s
        private val AUTH_REFRESH_INTERVAL = 45.seconds
        private const val HIDE_LOCKED_PREF_KEY = "hide_locked"
        private const val VIEWER_URL = "viewerUrl"
        private const val BOOK_PREFIX = "de"
        private const val MANGA_CATEGORY = "2"
        private const val BOOK_ITEM_SELECTOR = ".t-c-grid-shelf__item > .t-c-tile-card"
        private const val EPISODE_SELECTOR = ".p-episode__list a[data-book-uuid]"
        private val SCRIPT_REGEX = Regex("""^(\w+)=function\(\)\{[\s\S]*?\};""", RegexOption.MULTILINE)
    }
}
