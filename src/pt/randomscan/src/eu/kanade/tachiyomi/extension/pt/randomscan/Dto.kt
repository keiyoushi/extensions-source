package eu.kanade.tachiyomi.extension.pt.randomscan

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class MainPage(
    @SerialName("lancamentos")
    val latest: List<MangaDto>,
)

@Serializable
class SearchResponse(
    val obras: List<MangaDto>,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
class MangaDto(
    @JsonNames("titulo")
    private val title: String,
    private val capa: String,
    private val slug: String,
    @SerialName("is_adult")
    val isAdult: Boolean,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = "/$slug/",
        title = title,
        thumbnailUrl = baseUrl + capa,
    )
}

@Serializable
class MangaDetail(
    private val capa: String,
    private val titulo: String,
    private val alternativo: String?,
    private val autor: String?,
    private val artista: String?,
    private val estudio: String?,
    private val status: String,
    private val sinopse: String,
    private val ano: Int?,
    private val rank: Int?,
    private val dia: String?,
    private val tipo: String,
    private val generos: List<GenreDto>,
    val caps: List<ChapterDto>,
) {
    fun toSManga(baseUrl: String, slug: String) = SManga(
        url = "/$slug/",
        title = titulo,
        thumbnailUrl = baseUrl + capa,
        author = autor?.ifEmpty { null },
        artist = artista?.ifEmpty { null },
        status = when (status) {
            "Em Lançamento" -> SManga.Status.ONGOING
            "Finalizado" -> SManga.Status.COMPLETED
            "Hiato" -> SManga.Status.ON_HIATUS
            "Cancelada" -> SManga.Status.CANCELLED
            "Dropado" -> SManga.Status.DROPPED
            else -> SManga.Status.UNKNOWN
        },
        description = MarkdownDescription.Builder()
            .info(tipo, rank?.let { "$it° rank" })
            .description(sinopse)
            .build(),
        altTitles = alternativo?.split(", ").orEmpty(),
        extraInfo = listOf(
            SManga.ExtraInfo("Ano", ano?.toString()),
            SManga.ExtraInfo("Estúdio", estudio),
            SManga.ExtraInfo("Dia de lançamento", dia?.takeUnless { it == "Não Definido" }),
        ),
        genres = (listOf(tipo) + generos.map { it.name }),
        originalLanguage = when (tipo.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        },
    )
}

@Serializable
class GenreDto(
    val name: String,
)

@Serializable
class ChapterDto(
    val num: Double,
    private val data: String?,
    private val slug: String,
) {
    fun toSChapter(mangaSlug: String) = SChapter(
        url = slug,
        name = "Capítulo ${num.toString().removeSuffix(".0")}",
        chapterNumber = num.toFloat(),
        dateUpload = Instant.tryParse(data),
        memo = buildJsonObject { put("mangaSlug", mangaSlug) },
    )
}

@Serializable
class ChapterInfo(
    val obra: ChapterInfoManga,
    val files: Int,
)

@Serializable
class ChapterInfoManga(
    val id: Int,
)

@Serializable
class ReaderToken(
    @SerialName("i")
    val userId: Long,
    @SerialName("c")
    val chapter: String,
)
