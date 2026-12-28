package eu.kanade.tachiyomi.extension.pt.sakuramangas

import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.io.encoding.Base64

@Serializable
class UpdateDto(
    private val titulo: String,
    @SerialName("url_manga") private val url: String,
) {
    fun toSManga(baseUrl: String) = listedManga(url, titulo, baseUrl)
}

@Serializable
class PayloadDto(private val payload: String) {
    fun decode(): String {
        val bytes = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(payload)
        for (i in bytes.indices) {
            val key = PAYLOAD_KEY[i % PAYLOAD_KEY.length].code
            bytes[i] = ((bytes[i].toInt() xor key) - key - i).toByte()
        }
        return bytes.decodeToString()
    }
}

@Serializable
class CatalogueDto(val data: List<SeriesDto>, val hasMore: Boolean)

@Serializable
class SeriesDto(
    private val titulo: String,
    @SerialName("url_slug") private val slug: String,
) {
    fun toSManga(baseUrl: String) = listedManga("/obras/$slug", titulo, baseUrl)
}

@Serializable
class TagsDto(val genres: List<String>, val themes: List<String>)

private fun listedManga(url: String, title: String, baseUrl: String) = SManga(url = url, title = title, thumbnailUrl = "$baseUrl$url/$COVER_NAME")

const val COVER_NAME = "thumb_256.jpg"

private const val PAYLOAD_KEY = "S4kur4_Fl0w3r_K3y_S3cr3t_2026"
