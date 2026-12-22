package eu.kanade.tachiyomi.multisrc.catharsis

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.stringOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl

@Serializable
class MangaListDto(
    val data: List<MangaDto>,
    @SerialName("total_pages") val totalPages: Int,
)

@Serializable
class MangaDto(
    val id: Int,
    val slug: String,
    private val nombre: String,
    @SerialName("portada_url") private val portadaUrl: String?,
    private val descripcion: String?,
    private val estado: String?,
    private val tipo: String?,
    private val nsfw: Boolean = false,
    @SerialName("nombre_alt_1") private val nombreAlt1: String?,
    @SerialName("nombre_alt_2") private val nombreAlt2: String?,
    @SerialName("alt_titles") private val altTitles: List<String>?,
    @SerialName("alternative_names") private val alternativeNames: String?,
    private val autor: String?,
    @SerialName("author") private val authorEn: String?,
    private val artista: String?,
    @SerialName("artist") private val artistEn: String?,
    @SerialName("anio_lanzamiento") private val anioLanzamiento: JsonPrimitive?,
    @SerialName("release_year") private val releaseYear: JsonPrimitive?,
    @SerialName("fk_generos") private val generos: List<MangaGenreDto> = emptyList(),
    @SerialName("fk_scans") private val scan: ScanDto?,
    @SerialName("valoracion_promedio") private val ratingAverage: String?,
    @SerialName("valoracion_total") private val ratingCount: Int?,
) {
    val scanlator get() = scan?.nombre

    val isNovel get() = tipo == "novela"

    fun toSManga(mangaKey: String, baseUrl: String, defaultType: String?) = SManga.create().apply {
        url = mangaKey
        title = nombre.trim()
        author = autor ?: authorEn
        artist = artista ?: artistEn
        // The API sends the asset id, series pages its path
        thumbnailUrl = portadaUrl?.let { baseUrl.toHttpUrl().resolve(if (it.startsWith("/")) it else "/assets/$it")?.toString() }
        genres = buildList {
            (tipo ?: defaultType)?.let { add(typeName(it)) }
            addAll(generos.map { it.genre.nombre })
            if (nsfw) add("+18")
        }.distinct()
        originalLanguage = when (tipo?.lowercase()) {
            "manga" -> "ja"
            "manhwa", "manwha" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        description = MarkdownDescription.Builder()
            // The site prints "None" for series without a synopsis
            .description(descripcion?.takeUnless { it == "None" })
            .build()
        rating = SManga.Rating.of(ratingAverage?.toDoubleOrNull()?.takeIf { (ratingCount ?: 0) > 0 }, max = 5, votes = ratingCount)
        altTitles = listOfNotNull(nombreAlt1, nombreAlt2, alternativeNames) + this@MangaDto.altTitles.orEmpty()
        extraInfo = listOf(SManga.ExtraInfo("Año", (anioLanzamiento ?: releaseYear)?.stringOrNull))
        status = when (estado?.lowercase()) {
            "curso", "ongoing" -> SManga.Status.ONGOING
            "pausado" -> SManga.Status.ON_HIATUS
            "terminado" -> SManga.Status.COMPLETED
            "abandonado" -> SManga.Status.DROPPED
            else -> SManga.Status.UNKNOWN
        }
    }

    private fun typeName(tipo: String) = when (val type = tipo.lowercase()) {
        "manwha" -> "Manhwa"
        else -> type.replaceFirstChar(Char::uppercase)
    }
}

// The details response's chapters; listing rows don't carry them
@Serializable
class MangaChaptersDto(
    val capitulos: List<ChapterDto>,
)

@Serializable
class MangaGenreDto(
    @SerialName("generos_id") val genre: GenreDto,
)

@Serializable
class GenreDto(
    val id: String,
    val nombre: String,
)

@Serializable
class FilterDataDto(
    val genres: List<GenreDto>,
    val scans: List<ScanFilterDto>,
)

@Serializable
class ScanFilterDto(
    val id: Int,
    val nombre: String,
)

@Serializable
class ScanDto(
    val nombre: String,
)

@Serializable
class ChapterDto(
    val numero: Double,
    private val titulo: String?,
    val temporada: Int?,
    val estado: String?,
    @SerialName("fecha_publicacion") val fechaPublicacion: String?,
    @SerialName("date_created") val dateCreated: String?,
) {
    fun toSChapter(mangaUrl: String, scanlator: String?, dateUpload: Long) = SChapter.create().apply {
        val num = numero.toString().removeSuffix(".0")
        url = "$mangaUrl/$num"
        name = titulo?.takeIf(String::isNotBlank) ?: "Capítulo $num"
        chapterNumber = numero.toFloat()
        this.dateUpload = dateUpload
        this.scanlators = listOfNotNull(scanlator)
    }
}

@Serializable
class ApiErrorDto(
    val code: String?,
    val retryAfterMs: Long?,
)

@Serializable
class ReaderPassRequest(
    private val token: String,
    private val sitekey: String,
)

@Serializable
class LiveRequest(
    @SerialName("h") private val liveKey: String,
)

@Serializable
class LiveTokenDto(
    @SerialName("l") val token: String,
    val ttl: Long,
)
