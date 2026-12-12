package eu.kanade.tachiyomi.source.model

import android.net.Uri

@Suppress("Unused")
class Page(
    val index: Int,
    val url: String = "",
    var imageUrl: String? = null,
    var uri: Uri? = null,
) {
    /**
     * Key of the music playing on this page, not a url that expires. Consecutive pages with the same key are one
     * track, `null` is silence.
     *
     * @see SChapter.hasMusic
     * @since tachiyomix 1.7
     */
    var musicKey: String? = null
}
