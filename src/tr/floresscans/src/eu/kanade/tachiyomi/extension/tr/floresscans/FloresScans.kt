package eu.kanade.tachiyomi.extension.tr.floresscans

import eu.kanade.tachiyomi.multisrc.golgebahcesi.GolgeBahcesi
import keiyoushi.annotation.Source
import keiyoushi.network.rateLimit
import okhttp3.OkHttpClient

@Source
abstract class FloresScans : GolgeBahcesi() {

    // Mihon loads whole chapters and the server answers 429 past a burst of 100 pages, then 10 per second
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addReaderInterceptors()
        .rateLimit(10) { it.encodedPath.startsWith("/m/") }
}
