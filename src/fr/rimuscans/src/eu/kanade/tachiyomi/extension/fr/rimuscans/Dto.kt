package eu.kanade.tachiyomi.extension.fr.rimuscans

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl

@Serializable
class SeriesListDto(
    val series: List<SeriesEntryDto> = emptyList(),
    @SerialName("has_more") val hasMore: Boolean = false,
)

@Serializable
class SeriesEntryDto(
    private val slug: String,
    private val title: String,
    @SerialName("cover_url") private val coverUrl: String,
    private val views: Long?,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = "/manga/$slug",
        title = title,
        thumbnailUrl = coverUrl.toAbsoluteUrl(baseUrl),
        stats = SManga.Stats(views = views),
    )
}

@Serializable
class GenresDto(
    val genres: List<String> = emptyList(),
)

@Serializable
class HomeDto(
    val sorties: List<HomeEntryDto> = emptyList(),
)

@Serializable
class HomeEntryDto(
    private val slug: String,
    private val titre: String,
    private val cover: String,
    private val chapitres: List<HomeChapterDto> = emptyList(),
) {
    // ISO-8601 UTC strings, so they sort chronologically as text.
    val lastRelease get() = chapitres.maxOfOrNull { it.date.orEmpty() }.orEmpty()

    fun toSManga(baseUrl: String) = SManga(
        url = "/manga/$slug",
        title = titre,
        thumbnailUrl = cover.toAbsoluteUrl(baseUrl),
    )
}

@Serializable
class HomeChapterDto(
    val date: String?,
)

@Serializable
class SerieWrapperDto(
    private val texte: String?,
    private val serie: SerieDto,
) {
    fun toSManga(baseUrl: String, note: NoteDto?) = SManga(
        url = "/manga/${serie.slug}",
        title = serie.title,
        altTitles = serie.alternativeTitles,
        thumbnailUrl = serie.cover.toAbsoluteUrl(baseUrl),
        banner = serie.banner?.toAbsoluteUrl(baseUrl),
        author = serie.author?.trim()?.ifEmpty { null },
        artist = serie.artist?.trim()?.ifEmpty { null },
        description = MarkdownDescription.Builder().apply { description(texte) }.build(),
        genres = listOfNotNull(serie.typeLabel()) + serie.genres.map { it.nom },
        status = serie.statusValue(),
        originalLanguage = comicTypeLanguage(serie.type),
        readingMode = serie.readingMode(),
        contentRating = if (serie.isAdult) SManga.ContentRating.Adults else null,
        rating = SManga.Rating.of(note?.moyenne, max = 5, votes = note?.nombre),
        externalLinks = listOfNotNull(serie.externe?.let { SManga.ExternalLink("Patreon", it) }),
    )
}

@Serializable
class SerieDto(
    val slug: String,
    val title: String,
    val alternativeTitles: List<String> = emptyList(),
    val cover: String,
    val banner: String?,
    val type: String?,
    val status: String?,
    val author: String?,
    val artist: String?,
    val externe: String?,
    val genres: List<GenreDto> = emptyList(),
    val isAdult: Boolean = false,
) {
    fun typeLabel(): String? = when (type?.lowercase()) {
        "webtoon", "manhwa" -> "Manhwa"
        "manhua" -> "Manhua"
        "manga" -> "Manga"
        else -> type
    }

    fun statusValue(): SManga.Status = when (status?.lowercase()) {
        "ongoing" -> SManga.Status.ONGOING
        "completed" -> SManga.Status.COMPLETED
        "hiatus" -> SManga.Status.ON_HIATUS
        "cancelled" -> SManga.Status.CANCELLED
        "dropped" -> SManga.Status.DROPPED
        else -> SManga.Status.UNKNOWN
    }

    fun readingMode(): SManga.ReadingMode? = when (type?.lowercase()) {
        "webtoon", "manhwa", "manhua" -> SManga.ReadingMode.LongStrip
        else -> null
    }
}

@Serializable
class GenreDto(
    val nom: String,
)

@Serializable
class NoteDto(
    val moyenne: Double?,
    val nombre: Int?,
)

@Serializable
class NextChapterDto(
    val numero: Double,
    private val titre: String?,
    private val date: Long = 0,
    private val vignette: String?,
    // Early access chapters carry "avance"; "gratuitLe" is the epoch millis when the chapter turns free, if known.
    val avance: Boolean = false,
    val gratuitLe: Long?,
) {
    fun toSChapter(mangaSlug: String, scanlator: String, baseUrl: String, access: SChapter.ContentAccess) = SChapter(
        url = "/read/$mangaSlug/${numero.toNumeroString()}",
        name = buildName(),
        number = numero,
        dateUpload = date,
        scanlators = listOf(scanlator),
        thumbnail = vignette?.let { SChapter.Thumbnail(it.toAbsoluteUrl(baseUrl), aspectRatio = 202.0 / 120) },
        contentAccess = access,
    )

    private fun buildName(): String {
        val base = "Chapitre ${numero.toNumeroString()}"
        val clean = titre?.trim().orEmpty()
        return when {
            clean.isEmpty() || clean == base -> base
            clean.contains("Chapitre", ignoreCase = true) ||
                clean.contains("Chapter", ignoreCase = true) -> clean
            else -> "$base : $clean"
        }
    }
}

@Serializable
class ReaderDto(
    val total: Int = 0,
    val depart: BatchDto,
    val humain: HumainDto?,
)

@Serializable
class BatchDto(
    val billet: String,
    val lot: String?,
)

@Serializable
class HumainDto(
    val cle: String,
    val sujet: String?,
)

@Serializable
class LectureRequestDto(
    private val b: String,
    private val w: Boolean,
    private val n: Boolean,
    private val c: String?,
)

@Serializable
class LectureResponseDto(
    val l: String,
)

internal fun Double.toNumeroString(): String = if (this % 1.0 == 0.0) toLong().toString() else toString()

internal fun String.toAbsoluteUrl(baseUrl: String): String = baseUrl.toHttpUrl().resolve(this)?.toString() ?: this
