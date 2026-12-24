package eu.kanade.tachiyomi.multisrc.holytema

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class AjaxDto<T>(val data: T)

@Serializable
class ArchiveDto(
    val content: String,
    private val pagination: String? = null,
) {
    val hasNextPage get() = pagination?.contains("next page-numbers") == true
}

@Serializable
class GenreDto(val name: String, val slug: String)

@Serializable
class ReaderDto(
    @SerialName("chapter_id") val chapterId: Long,
    @SerialName("load_time") val loadTime: Long,
    @SerialName("page_token") val pageToken: String,
)

@Serializable
class AjaxVarsDto(val nonce: String)

@Serializable
class ImagesDto(
    private val urls: List<String>,
    private val k: String,
) {
    /** Page links, with [k] in the fragment for the page interceptor. */
    val pageUrls get() = urls.map { "$it#$k" }
}
