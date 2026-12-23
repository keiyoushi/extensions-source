package eu.kanade.tachiyomi.extension.th.mangalc

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import okhttp3.OkHttpClient
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Clock

@Source
abstract class MangaLc : Madara() {
    override val chapterDateFormat = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("th"))
    override val pageListParseSelector = ".reading-content img:not(a[href*=comicgo] img)"
    override val filterNonMangaItems = false

    override fun OkHttpClient.Builder.configureClient() = addNetworkInterceptor { chain ->
        val request = chain.request()
        val url = request.url
        val slug = url.encodedPathSegments.getOrNull(1)
        if (url.encodedPathSegments[0] != mangaSubString || slug.isNullOrEmpty()) {
            return@addNetworkInterceptor chain.proceed(request)
        }
        // Thai visitors are redirected to comicgo.to by the slug's non-Thai part; WordPress reads "nano.machine-" and "eleceed." as the plain slug
        val directUrl = url.newBuilder()
            .setEncodedPathSegment(1, "$slug-".replaceFirst('-', '.'))
            // Cloudflare caches this url for days, without new chapters
            .addQueryParameter("t", Clock.System.now().toEpochMilliseconds().toString())
            .build()
        // Stored paths and referers stay on the unaltered url
        chain.proceed(request.newBuilder().url(directUrl).build())
            .newBuilder()
            .request(request)
            .build()
    }
}
