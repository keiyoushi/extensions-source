package eu.kanade.tachiyomi.extension.fr.nebulascans

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class ListSeriesBody(
    @SerialName("p_q") private val query: String?,
    @SerialName("p_type") private val type: String?,
    @SerialName("p_statut") private val status: String?,
    @SerialName("p_genre_ids") private val genreIds: List<String>,
    @SerialName("p_exclude_genre_ids") private val excludedGenreIds: List<String>?,
    @SerialName("p_min_chap") private val minChapters: Int?,
    @SerialName("p_year_min") private val minYear: Int?,
    @SerialName("p_year_max") private val maxYear: Int?,
    @SerialName("p_min_note") private val minRating: Double?,
    @SerialName("p_sort") private val sort: String,
    @SerialName("p_limit") private val limit: Int,
    @SerialName("p_offset") private val offset: Int,
)

@Serializable
class SeriesDetailsBody(@SerialName("p_slug") private val slug: String)

@Serializable
class ReaderContextBody(@SerialName("p_chapter_id") private val chapterId: String)

@Serializable
class SimilarSeriesBody(
    @SerialName("p_series") private val seriesId: String,
    @SerialName("p_limit") private val limit: Int,
)

@Serializable
class SeriesDto(
    val id: String,
    private val slug: String,
    private val titre: String,
    private val type: String,
    @SerialName("cover_url") private val coverUrl: String?,
    private val statut: String?,
    private val synopsis: String?,
    private val note: Double?,
    @SerialName("note_count") private val noteCount: Int?,
    private val annee: Int?,
    private val genres: List<GenreDto>?,
    @SerialName("total_count") val totalCount: Int?,
) {
    val isNovel get() = type == "novel"

    fun toSManga() = SManga(
        url = slug,
        title = titre,
        thumbnailUrl = coverUrl,
        memo = buildJsonObject { put(NebulaScans.MEMO_ID, id) },
    )

    fun toDetailedSManga(teams: List<String>) = toSManga().apply {
        description = MarkdownDescription.Builder()
            .description(synopsis)
            .build()
        rating = note?.takeIf { (noteCount ?: 0) > 0 }?.let { SManga.Rating.of(it, max = 5, votes = noteCount) }
        extraInfo = listOf(
            SManga.ExtraInfo("Type", type.replaceFirstChar { it.uppercase() }),
            SManga.ExtraInfo("Année", annee?.toString()),
            SManga.ExtraInfo("Équipe", teams),
        )
        originalLanguage = when (type) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        genres = this@SeriesDto.genres.orEmpty().map { it.nom }
        status = when (statut) {
            "en_cours" -> SManga.Status.ONGOING
            "termine" -> SManga.Status.COMPLETED
            "pause" -> SManga.Status.ON_HIATUS
            "abandonne" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }
}

@Serializable
class GenreDto(
    val id: String,
    val nom: String,
)

@Serializable
class SeriesDetailsDto(
    val series: SeriesDto,
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    private val id: String,
    private val titre: String?,
    private val numero: Float,
    @SerialName("thumb_url") private val thumbUrl: String?,
    @SerialName("created_at") private val createdAt: String?,
) {
    fun toSChapter(): SChapter {
        val number = numero.toString().removeSuffix(".0")
        // Titles often repeat the number ("Ch.31", "Chapitre 312 - ...")
        val title = titre?.replace(TITLE_NUMBER_REGEX, "")?.replace(SPACES_REGEX, " ")?.trim()
        return SChapter(
            url = id,
            name = listOfNotNull("Chapitre $number", title?.ifEmpty { null }).joinToString(" - "),
            chapterNumber = numero,
            dateUpload = Instant.tryParse(createdAt),
            thumbnail = thumbUrl?.let { SChapter.Thumbnail(it, THUMBNAIL_ASPECT_RATIO) },
        )
    }

    companion object {
        private val TITLE_NUMBER_REGEX = Regex("""^\s*ch(?:apitre|\.)?\s*[\d.,]+\s*[-:]?""", RegexOption.IGNORE_CASE)
        private val SPACES_REGEX = Regex("""\s+""")

        // The site's chapter thumbnails are 320x200
        private const val THUMBNAIL_ASPECT_RATIO = 1.6
    }
}

@Serializable
class SeriesTeamDto(val team: TeamDto)

@Serializable
class TeamDto(val nom: String)

@Serializable
class SimilarSeriesDto(@SerialName("series_id") val seriesId: String)

@Serializable
class ReaderContextDto(val chapter: ReaderChapterDto)

@Serializable
class ReaderChapterDto(
    val pages: List<String>,
    val series: ReaderSeriesDto,
)

@Serializable
class ReaderSeriesDto(val slug: String)
