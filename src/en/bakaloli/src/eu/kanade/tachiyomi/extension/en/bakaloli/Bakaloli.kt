package eu.kanade.tachiyomi.extension.en.bakaloli

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.lib.cronet.cronet
import keiyoushi.lib.webviewpatch.stripRequestedWith
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import keiyoushi.utils.toJsonRequestBody
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.time.Clock
import kotlin.time.Instant

@Source
abstract class Bakaloli : KeiSource() {

    @Volatile
    private var webViewReady = false

    @Volatile
    private var sessionRenewedAt = Instant.DISTANT_PAST

    override fun Headers.Builder.configureHeaders() = set(FULL_VERSION_LIST, FULL_VERSION_LIST_VALUE)

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder {
        val appCookies = network.client.cookieJar
        val cookies = object : CookieJar {
            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                val (keys, cookies) = appCookies.loadForRequest(url).partition { it.name == KEY_COOKIE }
                if (keys.isNotEmpty()) {
                    val removal = Cookie.Builder().name(KEY_COOKIE).value("").hostOnlyDomain(url.host).path("/")
                        .expiresAt(0).secure().httpOnly().build()
                    appCookies.saveFromResponse(url, listOf(removal))
                }
                return cookies
            }

            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                appCookies.saveFromResponse(url, cookies.filter { it.name != KEY_COOKIE })
            }
        }
        return addInterceptor(::renewSession).cookieJar(cookies).cronet()
    }

    // The whole site is one folder tree (an h5ai index): every series is a folder of the root
    override suspend fun getPopularManga(page: Int) = MangasPage(series().map { it.toSManga(baseUrl) }, false)

    override suspend fun getLatestUpdates(page: Int) = MangasPage(
        series().sortedByDescending { it.lastModified }.map { it.toSManga(baseUrl) },
        false,
    )

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val mangas = series().map { it.toSManga(baseUrl) }.filter { it.title.contains(query.trim(), ignoreCase = true) }
        return MangasPage(mangas, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val folder = url.encodedPathSegments.first().ifEmpty { return null }
        return list("/$folder/").firstOrNull()?.toSManga(baseUrl)
    }

    // A series folder lists its chapter folders; a oneshot folder holds its pages itself
    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val items = list(manga.url)
        val folder = items.first()
        val chapterFolders = items.drop(1).filter { it.isFolder }
        val chapterList = if (chapterFolders.isEmpty()) {
            listOf(
                folder.toSChapter(baseUrl).apply {
                    name = ONESHOT
                    chapter_number = 1f
                },
            )
        } else {
            chapterFolders.map { it.toSChapter(baseUrl) }.sortedByDescending { it.chapter_number }
        }
        return SMangaUpdate(folder.toSManga(baseUrl), chapterList)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = list(chapter.url).drop(1)
        .filter { !it.isFolder && IMAGE_EXTENSIONS.any { extension -> it.href.endsWith(extension, ignoreCase = true) } }
        .sortedWith(compareBy({ it.number(baseUrl) }, { it.name(baseUrl) }))
        .mapIndexed { index, item -> Page(index, imageUrl = baseUrl + item.href) }

    private suspend fun series() = list("/").drop(1).filter { it.isFolder }

    // The first item is the folder itself, then its content
    private suspend fun list(href: String): List<ItemDto> {
        prepareWebView()
        val body = ListRequestDto("get", ListItemsDto(href, 1)).toJsonRequestBody()
        return client.post("$baseUrl/", Fetch.XHR, body).parseAs<ListDto>().items
    }

    private fun renewSession(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val sentAt = Clock.System.now()
        val response = chain.proceed(request)
        if (response.code != 403 || response.header("cf-mitigated") != null) return response
        response.close()
        synchronized(this) {
            if (sessionRenewedAt < sentAt) {
                chain.proceed(Request.Builder().url(baseUrl).headers(headers).fetch(Fetch.DOCUMENT).build()).close()
                sessionRenewedAt = Clock.System.now()
            }
        }
        return chain.proceed(request)
    }

    private suspend fun prepareWebView() {
        if (webViewReady) return
        runWebView<Unit> {
            setOriginMatchedHeader(FULL_VERSION_LIST, FULL_VERSION_LIST_VALUE, setOf(baseUrl))
            stripRequestedWith()
            resolve(Unit)
        }
        webViewReady = true
    }

    companion object {
        private const val FULL_VERSION_LIST = "Sec-CH-UA-Full-Version-List"
        private const val FULL_VERSION_LIST_VALUE = "\"\""
        private const val KEY_COOKIE = "__cf_key"
        private const val ONESHOT = "Oneshot"
        private val IMAGE_EXTENSIONS = listOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".avif")
    }
}
