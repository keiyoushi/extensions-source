package eu.kanade.tachiyomi.extension.en.xomanga

import android.util.LruCache
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.call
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
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Source
abstract class XoManga :
    KeiSource(),
    ConfigurableSource {
    private val preferences by getPreferencesLazy()

    private val latestLinks = LruCache<String, List<HttpUrl>>(4)

    private var failedRenewal: FailedRenewal? = null

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::renewExpiredLink)
        .rateLimit(10, 1.minutes) { it.encodedPath == PROTECTED_CHAPTER_PATH }

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val body = client.get("$baseUrl/our-works", Fetch.DOCUMENT).body.string()
        val block = EXCLUSIVE_REGEX.find(body)?.groupValues?.get(1) ?: return MangasPage(emptyList(), false)
        val exclusiveTitles = QUOTED_REGEX.findAll(block).map { it.groupValues[1].lowercase().trim().replace(Regex("""\s+"""), " ") }.toSet()
        val index = client.get("$baseUrl/index.json", Fetch.XHR).parseAs<IndexResponse>()
        val mangas = index.latest.filter { it.isExclusive(exclusiveTitles) }.map { it.toSManga(baseUrl) }
        return MangasPage(mangas, false)
    }

    // =============================== Latest ===============================

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val result = client.get("$baseUrl/index.json", Fetch.XHR).parseAs<IndexResponse>()
        val mangas = result.latest.map { it.toSManga(baseUrl) }
        return MangasPage(mangas, false)
    }

    // =============================== Search ===============================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val result = client.get("$baseUrl/index.json", Fetch.XHR).parseAs<IndexResponse>()
        val mangas = result.latest
            .filter { it.matchesQuery(query) }
            .map { it.toSManga(baseUrl) }
        return MangasPage(mangas, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val id = url.queryParameter("id") ?: return null
        val manga = SManga.create().apply {
            this.url = id
        }

        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false)
            .manga()
            .apply {
                initialized = true
                this.url = id
            }
    }

    // =========================== Manga Updates ============================

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val details = client.get("$baseUrl/manga/${manga.url}/details.json", Fetch.XHR).parseAs<DetailsResponse>()
        val hideVip = hideVIP()

        return SMangaUpdate(
            manga = details.toSManga(),
            chapters = details.chaptersList.mapNotNull { it.toSChapter(baseUrl, hideVip) },
        )
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/details.html?id=${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String {
        val url = "$baseUrl/${chapter.url}".toHttpUrl()
        val slug = url.pathSegments.first()
        val chapterNum = url.fragment
        val chapterUrl = "$baseUrl/reader.html".toHttpUrl().newBuilder()
            .addQueryParameter("id", slug)
            .addQueryParameter("ch", chapterNum)
            .build()
            .toString()
        return chapterUrl
    }

    // =============================== Pages ================================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = "$baseUrl/${chapter.url}".toHttpUrl()
        val slug = url.pathSegments.first()
        val chapterNum = url.fragment
        val data = client.get("$baseUrl/manga/$slug/chapters/$chapterNum.json", Fetch.XHR)
            .parseAs<ImageResponse>()
        val images = when {
            data.images != null -> data.images
            data.vip == true -> emptyList()
            data.protected -> client.call(protectedChapterRequest(slug, chapterNum!!))
                .parseAs<ProtectedChapterResponse>().pages
                .also { storeLinks(chapter.url, it) }
            else -> throw Exception("The site sent no images for this chapter")
        }

        return images.mapIndexed { i, url ->
            Page(i, imageUrl = url)
        }
    }

    private suspend fun protectedChapterRequest(slug: String, chapterNum: String): Request {
        val token = getTurnstileToken(baseUrl, TURNSTILE_SITE_KEY)
        return Request.Builder()
            .url("$baseUrl$PROTECTED_CHAPTER_PATH")
            .headers(headers)
            .post(ProtectedChapterRequest(slug, chapterNum, token).toJsonRequestBody())
            .fetch(Fetch.XHR)
            .build()
    }

    // Image links of protected chapters expire after 15 minutes: /xo-api/img/chapters/<slug>/<chapter>/<file>?e=&s=
    private fun renewExpiredLink(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.encodedPath.startsWith(PROTECTED_IMAGE_PATH)) return chain.proceed(request)

        val link = latestLink(request.url) ?: request.url
        val response = chain.proceed(request.newBuilder().url(link).build())
        if (response.code != 403) return response

        response.close()
        return chain.proceed(request.newBuilder().url(renewLink(chain, link)).build())
    }

    // A failed renewal replays for 10 s, so the chapter's other pages don't each show the captcha
    @Synchronized
    private fun renewLink(chain: Interceptor.Chain, expired: HttpUrl): HttpUrl {
        latestLink(expired)?.takeIf { it != expired }?.let { return it }
        if (chain.call().isCanceled()) throw IOException("Canceled")

        val (slug, chapterNum) = expired.pathSegments.drop(3)
        val chapterUrl = "$slug#$chapterNum"
        failedRenewal
            ?.takeIf { it.chapterUrl == chapterUrl && Clock.System.now() - it.failedAt < 10.seconds }
            ?.let { throw it.error }

        return try {
            val request = runBlocking { protectedChapterRequest(slug, chapterNum) }
            // On this call: a new one can wait forever for a dispatcher slot held by image calls
            val response = chain.proceed(request)
            if (!response.isSuccessful) {
                response.close()
                throw HttpException(response.code)
            }
            storeLinks(chapterUrl, response.parseAs<ProtectedChapterResponse>().pages)
            latestLink(expired) ?: throw IOException("The chapter's pages changed, clear the chapter cache")
        } catch (e: Exception) {
            val error = e as? IOException ?: IOException(e.message, e)
            if (!chain.call().isCanceled()) failedRenewal = FailedRenewal(chapterUrl, Clock.System.now(), error)
            throw error
        }
    }

    private class FailedRenewal(val chapterUrl: String, val failedAt: Instant, val error: IOException)

    private fun storeLinks(chapterUrl: String, pages: List<String>) {
        latestLinks.put(chapterUrl, pages.map { it.toHttpUrl() })
    }

    private fun latestLink(link: HttpUrl): HttpUrl? {
        val (slug, chapterNum) = link.pathSegments.drop(3)
        return latestLinks["$slug#$chapterNum"]?.find { it.encodedPath == link.encodedPath }
    }

    // ============================== Preferences ==============================
    private fun hideVIP(): Boolean = preferences.getBoolean(HIDE_LOCKED_CHAPTERS, true)
    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = HIDE_LOCKED_CHAPTERS
            title = HIDE_LOCKED_CHAPTERS_TITLE
            summaryOn = HIDE_LOCKED_CHAPTERS_SUM_ON
            summaryOff = HIDE_LOCKED_CHAPTERS_SUM_OFF
            setDefaultValue(true)
        }.let(screen::addPreference)
    }

    companion object {
        private val EXCLUSIVE_REGEX = Regex("""myExclusiveWorksTitles\s*=\s*\[([^]]+)]""", RegexOption.DOT_MATCHES_ALL)
        private val QUOTED_REGEX = Regex("""["']([^"'\n]+)["']""")
        private const val PROTECTED_CHAPTER_PATH = "/xo-api/chapter"
        private const val PROTECTED_IMAGE_PATH = "/xo-api/img/chapters/"
        private const val TURNSTILE_SITE_KEY = "0x4AAAAAAGbJa0fHRi94LRxJ"
        const val HIDE_LOCKED_CHAPTERS = "hide_vip_chapters"
        const val HIDE_LOCKED_CHAPTERS_TITLE = "Hide VIP chapters"
        const val HIDE_LOCKED_CHAPTERS_SUM_ON = "Chapters will be hidden"
        const val HIDE_LOCKED_CHAPTERS_SUM_OFF = "Chapters will be marked with an icon: \uD83D\uDD12"
    }
}
