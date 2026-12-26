package eu.kanade.tachiyomi.extension.tr.mangaship

import keiyoushi.source.model.Page
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl

@Serializable
class Manifest(
    private val keyBase64: String,
    private val pages: List<ManifestPage>,
) {
    fun toPages(chapterUrl: String): List<Page> = pages.mapIndexed { index, page ->
        val imageUrl = chapterUrl.toHttpUrl().resolve(page.url)!!.newBuilder().fragment(keyBase64).build()
        Page(index, url = chapterUrl, imageUrl = imageUrl.toString())
    }
}

@Serializable
class ManifestPage(val url: String)
