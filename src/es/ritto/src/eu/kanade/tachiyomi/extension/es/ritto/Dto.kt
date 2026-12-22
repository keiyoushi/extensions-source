package eu.kanade.tachiyomi.extension.es.ritto

import keiyoushi.source.model.SChapter
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class PaginationDto(
    private val pagina: Int,
    private val totalPaginas: Int,
) {
    fun hasNextPage() = pagina < totalPaginas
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
        SChapter.create().apply {
            url = version.href
            name = listOfNotNull(etiqueta, titulo).joinToString(" - ")
            scanlators = (listOf(version.scan) + version.colaboradores)
            number = numero
            contentAccess = if (version.bloqueo != null) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open
            dateUpload = version.publicado.toEpochMilliseconds()
        }
    }
}

@Serializable
class ChapterVersionDto(
    val href: String,
    val scan: String,
    val colaboradores: List<String>,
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
