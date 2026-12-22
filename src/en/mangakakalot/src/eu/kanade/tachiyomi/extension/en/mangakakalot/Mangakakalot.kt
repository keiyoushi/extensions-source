package eu.kanade.tachiyomi.extension.en.mangakakalot

import android.util.LruCache
import eu.kanade.tachiyomi.multisrc.mangabox.MangaBox
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonString
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

@Source
abstract class Mangakakalot : MangaBox() {

    override val mirrorLegacyMap = mapOf(
        "https://www.mangagoku.com" to false,
        "https://www.mangakakalove.com" to true,
    )

    /* ================================
     * Slug Utilities
     * ================================ */

    private val idSlugRegex = Regex("^[a-z]{2}\\d+$")

    private fun titleToSlug(title: String): String = title
        .lowercase(Locale.ENGLISH)
        .replace("[^a-z0-9\\s-]".toRegex(), "")
        .trim()
        .replace("[\\s-]+".toRegex(), "-")
        .trim('-')

    /**
     * Resolves download issues for very large chapters (~100+ pages).
     *
     * Mangakakalot slows down or rejects image-heavy requests when connections
     * are reused aggressively. Rate limiting alone (jitter) was insufficient.
     *
     * - Dispatcher limits parallel image requests
     * - "Connection: close" forces socket reset per image
     * - Prevents per-page stalls (30s to minutes) near chapter end
     */

    private val imageHeavyDispatcher = Dispatcher().apply {
        maxRequests = 8
        maxRequestsPerHost = 3
    }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        addInterceptor(::mergeImagesInterceptor)
        addInterceptor(::useAltCdnInterceptor)
        dispatcher(imageHeavyDispatcher)
        connectTimeout(30.seconds)
        readTimeout(60.seconds)
        writeTimeout(30.seconds)
        rateLimit(2, 1.seconds)
    }

    override fun computeMangaSlug(manga: SManga): String = super.computeMangaSlug(manga).let {
        if (it.matches(idSlugRegex)) titleToSlug(manga.title) else it
    }

    // The site's ids for a page's title and chapter, by the page's url
    private val pageIds = LruCache<String, Pair<String, String?>>(20)

    // Read by apps that show comments, which look these two up by name and exchange JSON with them.
    @Suppress("unused")
    fun getCommentFeeds(): String = listOf(
        CommentFeed("comments", "Comments", listOf("manga", "chapter"), lazyReplies = false),
    ).toJsonString()

    @Suppress("unused")
    suspend fun getComments(request: String): String {
        val query = request.parseAs<CommentRequest>()
        val pageUrl = query.chapter?.let { getChapterUrl(SChapter(it.url, it.title)) }
            ?: "$baseUrl/manga/${getMangaSlug(SManga(query.manga.url, query.manga.title))}"
        val (comicId, chapterId) = getPageIds(pageUrl)
        val url = "$baseUrl/api/comments".toHttpUrl().newBuilder().apply {
            addQueryParameter("target", if (query.chapter == null) "comic" else "chapter")
            addQueryParameter("comic_id", comicId)
            if (query.chapter != null) addQueryParameter("chapter_id", chapterId)
            addQueryParameter("page", query.page.toString())
            addQueryParameter("direction", "desc")
        }.build()

        return client.get(url, Fetch.XHR).parseAs<CommentsDto>().toCommentPage().toJsonString()
    }

    private suspend fun getPageIds(url: String): Pair<String, String?> = pageIds[url] ?: run {
        val html = client.get(url, Fetch.DOCUMENT).body.string()
        val comicId = COMIC_ID_REGEX.find(html)?.groupValues?.get(1)
            ?: throw Exception("This mirror has no comments")
        Pair(comicId, CHAPTER_ID_REGEX.find(html)?.groupValues?.get(1)).also { pageIds.put(url, it) }
    }
}

private val COMIC_ID_REGEX = Regex("""comicId\\":(\d+)""")
private val CHAPTER_ID_REGEX = Regex("""chapterId\\":(\d+)""")
