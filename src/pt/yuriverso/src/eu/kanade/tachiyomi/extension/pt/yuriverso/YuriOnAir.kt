package eu.kanade.tachiyomi.extension.pt.yuriverso

import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import keiyoushi.annotation.Source
import keiyoushi.lib.cronet.cronet
import keiyoushi.network.rateLimit
import keiyoushi.source.model.Page
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

@Source
abstract class YuriOnAir : MadaraNoAjax() {
    override val chapterDateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.forLanguageTag("pt-BR"))
    override val chapterMode = ChapterMode.MangaAjax
    override val genreDirectory = "manga-genero"
    override val archiveUrlSelector = ".post-title a:not(:has(.manga-title-badges))"

    override fun OkHttpClient.Builder.configureClient() = rateLimit(3, 1.seconds) { it.host.endsWith("staticflickr.com") }
        .rateLimit(1, 2.seconds) { !it.encodedPath.startsWith("/wp-content/uploads/") }
        .cronet()
        .addInterceptor(::flickrFallback)

    override fun getImageRequest(page: Page): Request {
        val rawUrl = page.imageUrl!!.trim().toHttpUrl()
        if (!rawUrl.host.endsWith("staticflickr.com")) {
            return super.getImageRequest(page)
        }

        // Flickr serves "_o" downsized; "_6k" returns the largest version it holds
        val path = rawUrl.encodedPath.replace(ORIGINAL_SIZE, "_6k.")

        return super.getImageRequest(page).newBuilder()
            .url(rawUrl.newBuilder().host("live.staticflickr.com").encodedPath(path).build())
            .header("Referer", "$baseUrl/")
            .build()
    }

    private fun flickrFallback(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (response.code != 404 || !request.url.host.endsWith("staticflickr.com") || !request.url.encodedPath.contains("_6k.")) {
            return response
        }
        response.close()
        val path = request.url.encodedPath.replace("_6k.", "_o.")
        return chain.proceed(request.newBuilder().url(request.url.newBuilder().encodedPath(path).build()).build())
    }

    companion object {
        private val ORIGINAL_SIZE = Regex("_o\\.(?=[a-z]+$)")
    }
}
