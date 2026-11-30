package eu.kanade.tachiyomi.multisrc.catharsis

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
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
    @SerialName("fk_generos") private val generos: List<MangaGenreDto> = emptyList(),
    @SerialName("fk_scans") private val scan: ScanDto?,
    @SerialName("valoracion_promedio") private val ratingAverage: String?,
    @SerialName("valoracion_total") private val ratingCount: Int?,
) {
    val scanlator get() = scan?.nombre

    fun toSManga(mangaKey: String, baseUrl: String, defaultType: String?) = SManga.create().apply {
        url = mangaKey
        title = nombre.trim()
        thumbnail_url = portadaUrl?.let { baseUrl.toHttpUrl().resolve("/assets/$it")?.toString() }
        genre = buildList {
            (tipo ?: defaultType)?.let { add(typeName(it)) }
            addAll(generos.map { it.genre.nombre })
            if (nsfw) add("+18")
        }.distinct().joinToString().takeIf { it.isNotEmpty() }
        description = MarkdownDescription.Builder()
            .rating(ratingAverage?.toDoubleOrNull()?.takeIf { (ratingCount ?: 0) > 0 }, max = 5, votes = ratingCount)
            // The site prints "None" for series without a synopsis
            .description(descripcion?.takeUnless { it == "None" })
            .altTitles(listOfNotNull(nombreAlt1, nombreAlt2), "Nombres alternativos")
            .build()
        status = when (estado?.lowercase()) {
            "curso", "ongoing" -> SManga.ONGOING
            "pausado" -> SManga.ON_HIATUS
            "terminado" -> SManga.COMPLETED
            "abandonado" -> SManga.CANCELLED
            else -> SManga.UNKNOWN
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
        chapter_number = numero.toFloat()
        date_upload = dateUpload
        this.scanlator = scanlator
    }
}

@Serializable
class SystemDto(
    @SerialName("cap_sitekey") val capSitekey: String,
    @SerialName("cap_api_endpoint") val capApiEndpoint: String,
)

@Serializable
class CapChallengeResponse(
    val challenge: CapChallenge,
    val token: String,
)

@Serializable
class CapChallenge(
    @SerialName("c") val count: Int,
    @SerialName("s") val saltSize: Int,
    @SerialName("d") val difficulty: Int,
)

@Serializable
class CapRedeemRequest(
    private val token: String,
    private val solutions: List<Int>,
)

@Serializable
class CapRedeemResponse(
    val success: Boolean,
    val token: String?,
)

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
class ReaderPassDto(
    val pass: String,
    val expiresAt: Long,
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
