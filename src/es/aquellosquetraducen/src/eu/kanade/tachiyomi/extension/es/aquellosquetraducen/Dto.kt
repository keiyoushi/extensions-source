package eu.kanade.tachiyomi.extension.es.aquellosquetraducen

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

private val driveIdRegex = Regex("""[-\w]{25,}""")

// Original file from Drive's image host; without "=s0" it caps the long side at 1600 px
fun driveImageUrl(id: String) = "https://lh3.googleusercontent.com/d/$id=s0"

@Serializable
class WorkDto(
    val titulo: String,
    private val sinopsis: String?,
    @SerialName("portadaURL") private val portadaUrl: String?,
    val tipo: String?,
    val estado: String?,
    private val generos: List<String?>?,
    private val likes: Long?,
    private val dislikes: Long?,
    private val visitas: Long?,
    val driveFolderId: String?,
) {
    val genres get() = generos.orEmpty().filterNotNull()
    val likeCount get() = likes ?: 0L
    val isNovel get() = tipo == "Novela"

    fun toSManga(id: String) = SManga.create().apply {
        url = "/obra.html?id=$id"
        title = titulo
        // The site keeps either a Drive file ID or a Drive link
        thumbnailUrl = portadaUrl?.let { cover ->
            driveIdRegex.find(cover)?.let { driveImageUrl(it.value) } ?: cover
        }
        description = MarkdownDescription.Builder()
            .info(
                likes?.let { "👍 $it" },
                dislikes?.let { "👎 $it" },
                visitas?.let { "$it visitas" },
            )
            .description(sinopsis)
            .build()
        genres = (listOfNotNull(tipo) + this@WorkDto.genres)
        originalLanguage = when (tipo?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        status = when (estado) {
            "emision" -> SManga.Status.ONGOING
            "pausa" -> SManga.Status.ON_HIATUS
            "finalizado" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
        initialized = true
    }
}

@Serializable
class FilesDto(val files: List<FileDto>)

@Serializable
class FileDto(
    val id: String,
    val name: String,
    private val createdTime: String?,
) {
    fun toSChapter(workId: String) = SChapter.create().apply {
        url = "/lector.html?obra=$workId&cap=$id"
        name = "Capítulo ${this@FileDto.name}"
        dateUpload = Instant.tryParse(createdTime)
    }
}
