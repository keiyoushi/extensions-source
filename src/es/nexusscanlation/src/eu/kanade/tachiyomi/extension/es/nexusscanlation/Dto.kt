package eu.kanade.tachiyomi.extension.es.nexusscanlation

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class DataDto<T>(
    val data: T,
)

@Serializable
class CatalogResponseDto(
    val data: List<CatalogEntryDto>,
    val meta: CatalogMetaDto,
)

@Serializable
class CatalogMetaDto(
    @SerialName("has_next")
    val hasNext: Boolean,
)

@Serializable
class CatalogEntryDto(
    private val slug: String,
    private val titulo: String,
    private val tipo: String,
    @SerialName("portada_url")
    private val portadaUrl: String,
) {
    val isNovel get() = tipo == NOVEL_TYPE

    fun toSManga() = SManga(
        url = slug,
        title = titulo,
        thumbnailUrl = portadaUrl.ifEmpty { null },
    )
}

@Serializable
class LandingResponseDto(
    @SerialName("latest_updates")
    val latestUpdates: List<LandingUpdateDto>,
)

@Serializable
class LandingUpdateDto(
    @SerialName("serie_slug")
    val serieSlug: String,
    @SerialName("serie_titulo")
    private val serieTitulo: String,
    private val tipo: String,
    @SerialName("portada_url")
    private val portadaUrl: String,
) {
    val isNovel get() = tipo == NOVEL_TYPE

    fun toSManga() = SManga(
        url = serieSlug,
        title = serieTitulo,
        thumbnailUrl = portadaUrl.ifEmpty { null },
    )
}

@Serializable
class SeriesPayloadDto(
    val serie: SeriesDto,
    private val capitulos: List<ChapterEntryDto>?,
) {
    fun toSChapterList() = capitulos.orEmpty().map { it.toSChapter(serie.slug) }
}

@Serializable
class SeriesDto(
    val slug: String,
    private val titulo: String,
    @SerialName("titulos_alt")
    private val titulosAlt: List<String>?,
    private val tipo: String,
    private val estado: String,
    private val clasificacion: String?,
    @SerialName("portada_url")
    private val portadaUrl: String,
    @SerialName("banner_url")
    private val bannerUrl: String,
    private val descripcion: String?,
    @SerialName("anio_publicacion")
    private val anioPublicacion: Int,
    private val generos: List<GenreDto>?,
    private val autores: List<CreditDto>?,
    @SerialName("vistas_total")
    private val vistasTotal: Long,
    @SerialName("likes_count")
    private val likesCount: Long,
    @SerialName("seguidores_count")
    private val seguidoresCount: Long,
) {
    val isNovel get() = tipo == NOVEL_TYPE

    fun toSManga() = SManga(
        url = slug,
        title = titulo,
        altTitles = titulosAlt.orEmpty(),
        thumbnailUrl = portadaUrl.ifEmpty { null },
        banner = bannerUrl.ifEmpty { null },
        author = creditedAs("autor"),
        artist = creditedAs("artista"),
        status = when (estado) {
            "en_emision" -> SManga.Status.ONGOING
            "finalizado" -> SManga.Status.COMPLETED
            "pausado" -> SManga.Status.ON_HIATUS
            "cancelado" -> SManga.Status.CANCELLED
            "proximamente" -> SManga.Status.UPCOMING
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = when (tipo) {
            "manhwa" -> "ko"
            "manga", "doujinshi" -> "ja"
            "manhua" -> "zh"
            else -> null
        },
        contentRating = when (clasificacion) {
            "+18" -> SManga.ContentRating.Adults
            "+15" -> SManga.ContentRating.Teen
            else -> null
        },
        description = MarkdownDescription.Builder().description(descripcion).build(),
        genres = listOf(tipo.replaceFirstChar(Char::uppercase)) + generos.orEmpty().map { it.nombre },
        extraInfo = listOf(SManga.ExtraInfo("Año", anioPublicacion.takeIf { it > 0 }?.toString())),
        stats = SManga.Stats(views = vistasTotal, likes = likesCount, followers = seguidoresCount),
        initialized = true,
    )

    private fun creditedAs(role: String): String? = autores.orEmpty()
        .filter { it.rol == role || it.rol == "ambos" }
        .joinToString { it.nombre }
        .ifEmpty { null }
}

@Serializable
class CreditDto(
    val nombre: String,
    val rol: String,
)

@Serializable
class ChapterEntryDto(
    private val slug: String,
    private val numero: Double,
    private val titulo: String?,
    @SerialName("published_at")
    private val publishedAt: String?,
    @SerialName("es_premium")
    private val esPremium: Boolean,
    @SerialName("grupo_nombre")
    private val grupoNombre: String?,
    private val vistas: Long,
) {
    fun toSChapter(seriesSlug: String) = SChapter(
        url = "$seriesSlug/$slug",
        name = buildString {
            append("Capítulo ", numero.toString().removeSuffix(".0"))
            if (!titulo.isNullOrEmpty()) append(" - ", titulo)
        },
        number = numero,
        scanlators = listOfNotNull(grupoNombre?.trim()),
        dateUpload = Instant.tryParse(publishedAt),
        contentAccess = if (esPremium) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
        stats = SChapter.Stats(views = vistas),
    )
}

@Serializable
class ChapterPagesDto(
    val id: String,
    val paginas: List<PageEntryDto>,
    // Scramble seeds and page keys, wrapped for the request's `X-Rs` public key
    @SerialName("r")
    val wrappedKeys: String?,
)

@Serializable
class PageEntryDto(
    private val url: String,
    private val orden: Int,
    @SerialName("sc")
    private val scramble: ScrambleDto?,
    @SerialName("e")
    private val encryption: Int?,
) {
    // `<cols>,<rows>,<seed>,<version>,<pageKey>` in the fragment of a protected page
    fun imageUrl(keys: UnwrappedKeysDto?): String {
        val pageKey = keys?.pageKeys?.get(orden.toString())
        if (scramble == null && encryption == null) return url

        val seed = keys?.seeds?.get(orden.toString())
        if ((scramble != null && seed == null) || (encryption != null && pageKey == null)) {
            throw Exception("Faltan las claves de las páginas")
        }
        return "$url#$SCRAMBLE_PREFIX${scramble?.columns ?: 0},${scramble?.rows ?: 0},${seed ?: 0},${scramble?.version ?: 1},${pageKey.orEmpty()}"
    }
}

@Serializable
class ScrambleDto(
    @SerialName("c") val columns: Int,
    @SerialName("r") val rows: Int,
    @SerialName("v") val version: Int = 1,
)

@Serializable
class UnwrappedKeysDto(
    @SerialName("k") val pageKeys: Map<String, String>?,
    @SerialName("s") val seeds: Map<String, Long>?,
)

@Serializable
class ErrorDto(
    val message: String?,
    @SerialName("captcha_required")
    val captchaRequired: Boolean = false,
)

@Serializable
class CaptchaVerifyRequestDto(
    @Suppress("unused")
    private val token: String,
)

@Serializable
class CaptchaVerifyResponseDto(
    @SerialName("captcha_pass")
    val captchaPass: String,
)

@Serializable
class GenreDto(
    val slug: String,
    val nombre: String,
)

private const val NOVEL_TYPE = "novel"
