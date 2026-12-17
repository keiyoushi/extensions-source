package eu.kanade.tachiyomi.extension.es.leermangaesp

import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class MangaListDto(
    val resultados: List<MangaDto>,
    val page: Int,
    @SerialName("total_pages") val totalPages: Int,
)

@Serializable
class MangaDto(
    private val slug: String,
    private val titulo: String,
    private val portada: String?,
    private val tipo: String?,
    private val demografia: String?,
    private val generos: List<String>?,
    @SerialName("fecha_publicacion") val fechaPublicacion: String?,
) {
    fun toSManga(imageBaseUrl: String) = SManga(
        url = slug,
        title = titulo,
        thumbnailUrl = portada?.let { "$imageBaseUrl/$it" },
        genres = listOfNotNull(tipo, demografia) + generos.orEmpty(),
        originalLanguage = when (tipo?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        },
    )
}
