package eu.kanade.tachiyomi.source.model

import android.net.Uri
import eu.kanade.tachiyomi.annotations.PreviewApi

@Suppress("Unused")
class Page(
    val index: Int,
    val url: String = "",
    var imageUrl: String? = null,
    var uri: Uri? = null,
) {

    /**
     * URL of the audio that should be playing while this page is shown, or `null` for silence.
     *
     * Consecutive pages with the same URL are one track; a different URL switches tracks. A track plays once, from
     * the first page that carries it, and is then silent until the URL changes; it doesn't loop.
     *
     * The URL is fetched with a GET through the source's
     * [client][eu.kanade.tachiyomi.source.online.HttpSource.client] and
     * [headers][eu.kanade.tachiyomi.source.online.HttpSource.headers], like page images, and must support Range
     * requests. A source whose audio links expire stores a stable URL and re-signs it in its own interceptor.
     *
     * On an app without it, setting it does nothing and reading it gives `null`.
     */
    @get:PreviewApi(since = "keiyoushi 1")
    @set:PreviewApi(since = "keiyoushi 1")
    var backgroundMusicUrl: String?
        get() = throw Exception("Stub!")
        set(value) = throw Exception("Stub!")
}
