package eu.kanade.tachiyomi.extension.pt.xxxyaoi

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okio.ByteString.Companion.decodeBase64

internal object ReaderList {

    /** The reader's page image urls in page order, from [lists] of [documentUrl], checked against [pageUrl], a page it loaded. */
    fun pageUrls(lists: List<ReaderData>, documentUrl: String, pageUrl: String): List<String>? {
        val dataUrl = documentUrl.toHttpUrl().resolve(DATA_PATH)!!.toString()
        val loaded = pageUrl.toHttpUrl()
        return lists.firstNotNullOfOrNull { pageUrls(it, dataUrl, loaded) }
    }

    private fun pageUrls(list: ReaderData, dataUrl: String, loaded: HttpUrl): List<String>? {
        val (strings, numbers) = list.data.values.filterIsInstance<JsonPrimitive>().partition { it.isString }
        val keys = strings.map { it.content }.filter { it.isNotEmpty() }
        val counts = numbers.mapNotNull { it.intOrNull }
        val arrays = list.data.values.filterIsInstance<JsonArray>().mapNotNull { array ->
            array.map { entry -> (entry as? JsonPrimitive)?.contentOrNull?.decodeBase64()?.toByteArray()?.reversedArray() ?: return@mapNotNull null }
        }
        for (entries in arrays) {
            for (key in keys) {
                val urls = entries.map { bytes ->
                    ByteArray(bytes.size) { i ->
                        val (shift, mask) = list.terms[i]
                        (((bytes[i] + shift) and 0xFF) xor key[i % key.length].code xor mask).toByte()
                    }.decodeToString().let { if (it.startsWith("~")) dataUrl + it.substring(1) else it }
                }
                for (count in counts) {
                    val (shown, pages) = urls.take(count) to urls.drop(count)
                    if (loaded in pages.map { it.toHttpUrlOrNull() } && pages.all { IMAGE_PATH in it } && shown.none { IMAGE_PATH in it }) return pages
                }
            }
        }
        return null
    }

    const val IMAGE_PATH = "/WP-manga/data/"

    private const val DATA_PATH = "/wp-content/uploads$IMAGE_PATH"
}
