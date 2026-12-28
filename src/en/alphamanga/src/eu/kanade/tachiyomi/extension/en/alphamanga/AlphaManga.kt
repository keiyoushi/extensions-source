package eu.kanade.tachiyomi.extension.en.alphamanga

import android.webkit.CookieManager
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.setDesktopUserAgent
import keiyoushi.network.setMobileUserAgent
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.WebViewTimeoutException
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.readUShortLittleEndian
import keiyoushi.utils.runWebViewBlocking
import keiyoushi.utils.string
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import kotlin.io.encoding.Base64

@Source
abstract class AlphaManga :
    KeiSource(),
    ConfigurableSource {
    override val supportsLatest = false
    private val preferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::wafInterceptor)
        .addInterceptor(ImageInterceptor())

    // CloudFront answers every request with an AWS WAF JavaScript challenge until an aws-waf-token
    // cookie is set, which only the challenge script can mint, so let a WebView run it and retry.
    private fun wafInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val sentToken = wafToken()
        val response = chain.proceed(request)
        if (!response.isWafChallenge()) return response
        response.close()

        synchronized(this) {
            if (wafToken() == sentToken) {
                try {
                    runWebViewBlocking<Unit>(chain.call()) {
                        userAgent = request.header("User-Agent")!!
                        blockImages = true
                        poll { if (wafToken().let { it != null && it != sentToken }) resolve(Unit) }
                        loadUrl(baseUrl)
                    }
                } catch (e: WebViewTimeoutException) {
                    throw IOException("The site's security check did not pass, open it in WebView and try again", e)
                }
            }
        }

        return chain.proceed(request)
    }

    private fun Response.isWafChallenge() = code == 202 && header("x-amzn-waf-action") == "challenge"

    // The challenge script sets the token from JavaScript, which only CookieManager sees while the WebView runs
    private fun wafToken(): String? = CookieManager.getInstance().getCookie(baseUrl)
        ?.split("; ")
        ?.firstOrNull { it.startsWith("aws-waf-token=") }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genre = filters.firstInstanceOrNull<GenreFilter>()?.value
        val status = filters.firstInstanceOrNull<StatusFilter>()?.value
        val url = "$baseUrl/manga/search.json".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("progress", status)
            .addQueryParameter("genre", genre)
            .addQueryParameter("page", page.toString())
            .build()
        val result = client.get(url, Fetch.XHR).parseAs<SearchResponse>()
        val mangas = result.data.map { it.toSManga() }
        return MangasPage(mangas, result.hasMore)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val hideLocked = preferences.getBoolean(HIDE_LOCKED_PREF_KEY, false)
        return SMangaUpdate(
            manga = details@{
                if (!fetchDetails) return@details manga
                val document = client.get(getMangaUrl(manga), desktopHeaders, Fetch.DOCUMENT).asJsoup()
                SManga.create().apply {
                    title = document.selectFirst("h1.c-h1")!!.text()
                    author = document.select("h3.p-manga-detail__about-label")
                        .filter { it.text().contains("Author") }
                        .joinToString { it.text().substringBeforeLast("/").trim() }
                    artist = document.select("h3.p-manga-detail__about-label")
                        .filter { it.text().contains("Illustrator") }
                        .joinToString { it.text().substringBeforeLast("/").trim() }
                    description = document.selectFirst("p.p-manga-detail__about-overview-text")?.text()
                    genres = document.select(".p-manga-detail__tags .c-tag").map { it.text() }
                    status = when (document.selectFirst(".p-manga-detail__status p")?.text()) {
                        "Ongoing" -> SManga.Status.ONGOING
                        "Completed" -> SManga.Status.COMPLETED
                        "Suspended" -> SManga.Status.ON_HIATUS
                        else -> SManga.Status.UNKNOWN
                    }
                    thumbnailUrl = document.selectFirst("img.p-manga-detail__banner-image")?.absUrl("src")
                }
            },
            chapters = episodes@{
                if (!fetchChapters) return@episodes chapters
                client.get("$baseUrl/manga/${manga.url}/episodes.json", Fetch.XHR).parseAs<ChapterResponse>().episodes
                    .filter { !hideLocked || !it.isLocked }
                    .map { it.toSChapter(manga.url) }
            },
        )
    }

    // load desktop selectors
    private val desktopHeaders get() = headersBuilder()
        .setDesktopUserAgent()
        .build()

    // force mobile ua for high resolution images
    private val mobileHeaders get() = headersBuilder()
        .setMobileUserAgent()
        .build()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), mobileHeaders, Fetch.DOCUMENT).asJsoup()
        val viewer = document.selectFirst("viewer-manga-vertical") ?: throw Exception("Log in via WebView and rent or purchase this chapter to read.")

        val pages = viewer.attr("v-bind:pages").parseAs<List<String>>()
        val keys = viewer.attr("placeholder").extractKeys()

        // "first", "last" and "" stand for the viewer's own pages, which have no key
        return pages.filter { it.startsWith("http") }.mapIndexed { index, url ->
            val keyEncoded = Base64.encode(keys[index])
            Page(index, imageUrl = "$url#key=$keyEncoded")
        }
    }

    private fun String.extractKeys(): List<ByteArray> {
        val raw = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(substringAfter("base64,"))

        val keys = mutableListOf<ByteArray>()
        var pos = 33 // right after the PNG signature + IHDR chunk
        while (pos + 2 <= raw.size) {
            val count = raw.readUShortLittleEndian(pos)
            val length = count * 8
            val dataStart = pos + 2
            val dataEnd = dataStart + length
            if (dataEnd > raw.size) break
            keys.add(raw.copyOfRange(dataStart, dataEnd))
            pos = dataEnd
        }
        return keys
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        Filter.Header("Note: Search and active filters are applied together"),
        StatusFilter(),
        GenreFilter(),
    )

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/manga/${chapter.memo["titleId"]!!.string}/${chapter.url}?mode=vertical"

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = HIDE_LOCKED_PREF_KEY
            title = "Hide Locked Chapters"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    companion object {
        private const val HIDE_LOCKED_PREF_KEY = "hide_locked"
    }
}
