package eu.kanade.tachiyomi.extension.pt.littletyrant

import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.network.HttpException
import keiyoushi.annotation.Source
import keiyoushi.network.DEFAULT_CACHE_CONTROL
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import okhttp3.Cookie
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

@Source
abstract class LittleTyrant : Madara() {
    override val chapterDateFormat = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.forLanguageTag("pt-BR"))

    override fun OkHttpClient.Builder.configureClient() = apply {
        addNetworkInterceptor(ImageDecoderInterceptor())
        rateLimit(3, 1.seconds)
    }

    // =============================== Popular =================================

    override fun archiveSelector() = "[id*=-entry-]"
    override val archiveUrlSelector = ".card-info a"
    override fun Element.postId() = id().substringAfterLast('-')
    // =============================== Details =================================

    override val mangaDetailsSelectorDescription = ".summary-text-scroll"
    override val mangaDetailsSelectorAuthor = ".attr-label:contains(AUTOR) + .attr-value"
    override val mangaDetailsSelectorArtist = ".attr-label:contains(ARTISTA) + .attr-value"
    override val mangaDetailsSelectorStatus = ".attr-label:contains(STATUS) + .attr-value"

    // =============================== Chapters =================================

    override val chapterNameSelector = "[class*=-chapter-name]"
    override val chapterDateSelector = "[class*=-chapter-date]"

    // The theme takes the date from the first image's alt text, which here is the chapter thumbnail's
    override fun chapterFromElement(element: Element, mangaPath: String) = super.chapterFromElement(element, mangaPath)?.apply {
        dateUpload = parseChapterDate(element.selectFirst(chapterDateSelector)?.text())
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val update = super.getMangaUpdate(manga, chapters, fetchDetails, fetchChapters)
        return SMangaUpdate(update.manga) {
            try {
                update.chapters()
            } catch (e: LoginRequiredException) {
                e.newestChapters + chapters.olderThan(e.newestChapters)
            }
        }
    }

    // The app deletes the chapters missing from the list, so keep the saved ones the site no longer lists
    private fun List<SChapter>.olderThan(newest: List<SChapter>): List<SChapter> {
        val newestSlugs = newest.map { it.url }.toSet()
        return drop(indexOfLast { it.url.trimEnd('/').substringAfterLast('/') in newestSlugs } + 1)
    }

    /** The site lists only the newest chapters to visitors who are not logged in. */
    private class LoginRequiredException(val newestChapters: List<SChapter>) : Exception()

    override suspend fun fetchChapters(
        mangaPath: String,
        id: String,
        mangaPage: Document?,
    ): List<SChapter> {
        val document = mangaPage ?: error("Manga page is required for this chapter mode")
        val chapters = parseChapterList(document, mangaPath).toMutableList()
        val url = "$baseUrl/wp-admin/admin-ajax.php"
        var offset = document.selectFirst("#btn-load-more-chapters")?.attr("data-offset")?.toIntOrNull()
        while (offset != null) {
            val form = FormBody.Builder()
                .add("action", "load_more_chapters")
                .add("manga_id", id)
                .add("offset", offset.toString())
                .build()
            val response = client.post(url, Fetch.XHR.from(mangaPath), form, ensureSuccess = false)
            if (response.code == 401) {
                response.close()
                throw LoginRequiredException(chapters)
            }
            if (!response.isSuccessful) {
                response.close()
                throw HttpException(response.code)
            }
            val dto = response.parseAs<ChapterDto>()
            chapters += dto.toJsoup(baseUrl).select(chapterListSelector()).mapNotNull { chapterFromElement(it, mangaPath) }
            offset = if (dto.isEmpty()) null else offset + 12
        }

        return chapters
    }

    // =============================== Pages =================================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()

        val script = document.selectFirst("script:containsData(_proxyUrls)")?.data()
            ?: return emptyList()

        val pages = PROXY_URLS_REGEX.find(script)?.groupValues?.last() ?: return emptyList()
        val themePath = BASE_URL_PAGE_REGEX.find(script)?.groupValues?.last()
            ?.replace("\\/", "/")
            ?.toHttpUrlOrNull() ?: return emptyList()

        // The reader makes its nonce from 24 random bytes in the browser
        val nonce = Random.nextBytes(24).toHexString()
        val token = getToken(themePath, nonce)

        val baseUrl = "${themePath.scheme}://${themePath.host}"

        return pages
            .parseAs<List<String>>()
            .mapIndexed { index, pathSegment ->
                val decodePath = URLDecoder.decode(pathSegment, StandardCharsets.UTF_8.name())
                val imageUrl = "$baseUrl$decodePath".toHttpUrl().newBuilder()
                    .addQueryParameter("t_force", Clock.System.now().toEpochMilliseconds().toString())
                    .fragment(token)
                    .build().toString()
                Page(index, imageUrl = imageUrl)
            }
    }

    private suspend fun getToken(pageBaseUrl: HttpUrl, nonce: String): String {
        val pageHeaders = headersBuilder()
            .set("X-Reader-Sec", "tiraninha-web")
            .build()
        val url = pageBaseUrl.newBuilder()
            .addPathSegment("gatekeeper.php")
            .addQueryParameter("t", Clock.System.now().toEpochMilliseconds().toString())
            .addQueryParameter("browser_nonce", nonce)
            .build()
        client.cookieJar.saveFromResponse(url, listOf(Cookie.parse(url, "lt_browser_nonce=$nonce; path=/")!!))
        return client.get(url, pageHeaders, Fetch.XHR).body.string()
    }

    // =============================== Images =================================

    override fun getImageRequest(page: Page): Request {
        val imageHeaders = headers.newBuilder()
            .set("X-Reader-Sec", "tiraninha-web")
            .build()
        return Request.Builder()
            .url(page.imageUrl!!)
            .headers(imageHeaders)
            .cacheControl(DEFAULT_CACHE_CONTROL)
            // The reader loads its images from a script; the site answers 403 to an <img> request
            .fetch(Fetch.XHR)
            .build()
    }

    companion object {
        private val PROXY_URLS_REGEX = """_proxyUrls\s*=\s*(\[[^]]+])""".toRegex(RegexOption.IGNORE_CASE)
        private val BASE_URL_PAGE_REGEX = """_themePath\s+=\s+"([^"]+)""".toRegex(RegexOption.IGNORE_CASE)
    }
}
