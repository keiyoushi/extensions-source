package eu.kanade.tachiyomi.extension.en.manhwatoon

import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.multisrc.madara.MadaraBase.ChapterMode
import keiyoushi.annotation.Source
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import kotlin.time.Duration.Companion.seconds

@Source
abstract class ManhwaToon : Madara() {
    override val chapterMode = ChapterMode.MangaAjax

    // The site's "ember" child theme drops data-post-id from its cards
    override val supportsPostId = false
    override val mangaSubString = "manhwa"
    override val genreDirectory = "manhwa-genre"

    override fun archiveSelector() = "article.ember-card"
    override val archiveUrlSelector = "h3 a"

    override val mangaDetailsSelectorTitle = ".mt-detail-info h1"
    override val mangaDetailsSelectorThumbnail = ".mt-detail-cover img"
    override val mangaDetailsSelectorAuthor = ".mt-creators a[href*=/manhwa-author/]"
    override val mangaDetailsSelectorArtist = ".mt-creators a[href*=/manhwa-artist/]"
    override val mangaDetailsSelectorStatus = ".mt-information dt:containsOwn(Status) + dd"
    override val mangaDetailsSelectorGenre = ".mt-detail-genres a"
    override val seriesTypeSelector = ".mt-information dt:containsOwn(Type) + dd"
    override val altNameSelector = "details.mt-alternative p"

    // The image CDN answers some chapter pages with its HTML "Page Not Found" document and a 200 for
    // minutes at a time; the site's own chapter loader retries them on this schedule
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor { chain ->
        val request = chain.request()
        var response = chain.proceed(request)
        if ("/WP-manga/data/" !in request.url.encodedPath) return@addInterceptor response
        for (delay in IMAGE_RETRY_DELAYS) {
            if (response.body.contentType()?.subtype != "html") break
            response.close()
            Thread.sleep(delay)
            response = chain.proceed(request.newBuilder().cacheControl(CacheControl.FORCE_NETWORK).build())
        }
        response
    }

    companion object {
        private val IMAGE_RETRY_DELAYS = listOf(2.seconds, 5.seconds, 12.seconds, 25.seconds).map { it.inWholeMilliseconds }
    }
}
