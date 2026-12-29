package eu.kanade.tachiyomi.extension.fr.devilscan

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.escapeMarkdown
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl

@Serializable
class SeriesListDto(
    val series: List<SeriesEntryDto> = emptyList(),
    @SerialName("has_more") val hasMore: Boolean = false,
)

@Serializable
class SeriesEntryDto(
    val slug: String,
    val title: String,
    @SerialName("cover_url") val coverUrl: String,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = "/manga/$slug",
        title = title,
        thumbnailUrl = baseUrl + coverUrl,
    )
}

@Serializable
class HomeDto(
    val sorties: List<LatestEntryDto>,
)

@Serializable
class LatestEntryDto(
    private val slug: String,
    private val titre: String,
    private val cover: String,
    private val chapitres: List<LatestChapterDto>,
) {
    // ISO-8601 UTC strings, so they sort chronologically as text.
    val lastRelease get() = chapitres.maxOfOrNull { it.date }.orEmpty()

    fun toSManga(baseUrl: String) = SeriesEntryDto(slug, titre, cover).toSManga(baseUrl)
}

@Serializable
class LatestChapterDto(
    val date: String,
)

@Serializable
class GenresDto(
    val genres: List<String> = emptyList(),
)

@Serializable
class DetailsDto(
    private val texte: String?,
    private val serie: SerieDto,
) {
    fun toSManga(baseUrl: String, rating: RatingDto?): SManga {
        val type = if (serie.type == "webtoon") "Manhwa" else "Manga"
        return SManga(
            url = "/manga/${serie.slug}",
            title = serie.title,
            altTitles = serie.alternativeTitles,
            thumbnailUrl = baseUrl + serie.cover,
            banner = serie.banner?.let { baseUrl + it },
            artist = serie.artist,
            author = serie.author,
            status = when (serie.status) {
                "ongoing" -> SManga.Status.ONGOING
                "completed" -> SManga.Status.COMPLETED
                "hiatus" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
            rating = rating?.let { SManga.Rating.of(it.moyenne, 5, it.nombre) },
            description = texte?.escapeMarkdown(),
            genres = listOf(type) + serie.genres.map { it.nom },
            readingMode = if (serie.type == "webtoon") SManga.ReadingMode.LongStrip else null,
        )
    }
}

@Serializable
class SerieDto(
    val slug: String,
    val title: String,
    val alternativeTitles: List<String>,
    val cover: String,
    val banner: String?,
    val type: String,
    val status: String,
    val author: String?,
    val artist: String?,
    val genres: List<GenreDto>,
)

@Serializable
class RatingDto(
    val moyenne: Double,
    val nombre: Int,
)

@Serializable
class GenreDto(
    val nom: String,
)

@Serializable
class NextChapterDto(
    val numero: Double,
    private val titre: String?,
    private val date: Long,
    private val vignette: String?,
    @SerialName("avance") val isPremium: Boolean = false,
) {
    fun toSChapter(baseUrl: String, mangaSlug: String): SChapter {
        val numberString = numero.toString().removeSuffix(".0")
        return SChapter(
            url = "/read/$mangaSlug/$numberString",
            name = listOfNotNull("Chapitre $numberString", titre).joinToString(" : "),
            number = numero,
            scanlators = listOf("Devil Scan"),
            dateUpload = date,
            // Either a path or a full url to another host
            thumbnail = vignette?.let { SChapter.Thumbnail(baseUrl.toHttpUrl().resolve(it)!!.toString(), 202.0 / 120) },
            contentAccess = if (isPremium) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
        )
    }
}

@Serializable
class ReaderDto(
    val depart: FirstBatchDto,
    val humain: JsonObject?,
)

@Serializable
class FirstBatchDto(
    val billet: String,
    val lot: String,
)

// "w" says the browser is automated and "n" that its built-in functions were checked. This isn't a browser, so "n" is false.
@Serializable
class BatchRequestDto(
    private val b: String,
    private val w: Boolean,
    private val n: Boolean,
)

@Serializable
class BatchDto(
    val l: String,
)
