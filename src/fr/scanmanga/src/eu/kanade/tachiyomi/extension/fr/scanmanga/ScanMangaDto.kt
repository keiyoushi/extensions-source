package eu.kanade.tachiyomi.extension.fr.scanmanga

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class PageDto(
    val f: String, // filename
    val e: String, // extension
)

@Serializable
class UrlPayload(
    private val dN: String,
    private val s: String,
    private val v: String,
    private val c: String,
    private val p: Map<String, PageDto>,
) {
    fun imageUrls(): List<String> = p.entries
        .filter { it.key.toIntOrNull() != null }
        .sortedBy { it.key.toInt() }
        .map { (_, page) -> "https://$dN/$s/$v/$c/${page.f}.${page.e}" }
}

@Serializable
class ReaderEvent(
    val lelCall: LelCall?,
    val status: Int = 0,
    val challenge: Boolean = false,
)

@Serializable
class LelCall(
    val url: String,
    val headers: Map<String, String>,
    val body: String,
)

@Serializable
class MangaSearchDto(
    val title: List<MangaItemDto>?,
)

@Serializable
class MangaItemDto(
    @SerialName("nom_match") val nomMatch: String,
    val url: String,
    val image: String,
)
