package eu.kanade.tachiyomi.extension.es.ritto

import keiyoushi.source.model.SChapter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class CatalogDto(
    private val tandas: Int,
    private val porTanda: Int,
    private val total: Int,
) {
    // Each page lists the works of the previous ones again
    fun previousWorks() = (tandas - 1) * porTanda

    fun hasNextPage() = tandas * porTanda < total
}

@Serializable
class ChapterListDto(
    val filas: List<ChapterRowDto>,
)

// One row per chapter number, one version per scan
@Serializable
class ChapterRowDto(
    private val numero: Double,
    private val etiqueta: String,
    private val titulo: String?,
    private val versiones: List<ChapterVersionDto>,
) {
    fun toSChapters() = versiones.map { version ->
        SChapter(
            url = version.href,
            name = listOfNotNull(etiqueta, titulo).joinToString(" - "),
            dateUpload = version.publicado.toEpochMilliseconds(),
            number = numero,
            scanlators = listOf(version.scan) + version.colaboradores,
            contentAccess = if (version.bloqueo != null) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
        )
    }
}

@Serializable
class ChapterVersionDto(
    val href: String,
    val scan: String,
    @SerialName("con")
    val colaboradores: List<String>,
    @SerialName("iso")
    val publicado: Instant,
    val bloqueo: String?,
)

@Serializable
class ReaderDto(
    val servidores: List<ServerDto>,
)

@Serializable
class ServerDto(
    val paginas: List<String>,
)

@Serializable
class FilterDataDto(
    val generos: List<FilterOptionDto>,
    val categorias: List<FilterOptionDto>,
    private val etiquetas: List<FilterOptionDto>,
) {
    // "Novela Original" lists only text novels
    fun labels() = etiquetas.filter { it.slug != "novela-original" }
}

@Serializable
class FilterOptionDto(
    val slug: String,
    private val nombre: String,
) {
    fun toOption() = nombre to slug
}
