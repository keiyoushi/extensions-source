package eu.kanade.tachiyomi.extension.tr.hayalistic

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.Jsoup
import kotlin.time.Instant

@Serializable
class SeriesListDto(
    val items: List<SeriesDto>,
    val pagination: PaginationDto,
)

@Serializable
class PaginationDto(
    val page: Int,
    val pages: Int,
)

@Serializable
class SeriesDetailsDto(val item: SeriesDto)

@Serializable
class SeriesDto(
    private val slug: String,
    private val title: String,
    private val alternativeTitles: List<String>,
    private val description: String,
    private val coverUrl: String,
    private val status: String,
    private val type: String,
    private val rating: RatingDto?,
    private val genres: List<NameDto>,
    private val tags: List<NameDto>,
    private val authors: List<NameDto>,
    private val artists: List<NameDto>,
    private val teamAssignments: List<TeamAssignmentDto> = emptyList(),
) {
    val isNovel get() = type == "novel"

    fun toSManga(baseUrl: String) = SManga(
        url = "/manga/$slug/",
        title = title,
        thumbnailUrl = coverUrl,
        author = authors.joinToString { it.name }.ifEmpty { null },
        artist = artists.joinToString { it.name }.ifEmpty { null },
        status = when (status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        altTitles = alternativeTitles,
        rating = SManga.Rating.of(rating?.average, max = 10, votes = rating?.count),
        extraInfo = listOf(
            SManga.ExtraInfo("Çevirmen", teamAssignments.filter { it.role == "TRANSLATOR" }.map { it.user.displayName }),
            SManga.ExtraInfo("Editör", teamAssignments.filter { it.role == "EDITOR" }.map { it.user.displayName }),
        ),
        description = MarkdownDescription.Builder()
            .description(Jsoup.parseBodyFragment(description, baseUrl).body(), keepNewlines = true)
            .build(),
        genres = listOf(type.replaceFirstChar { it.uppercase() }) + genres.map { it.name } + tags.map { it.name },
    )
}

@Serializable
class RatingDto(
    val average: Double?,
    val count: Int,
)

// Only the details endpoint has the series' team
@Serializable
class TeamAssignmentDto(
    val role: String,
    val user: TeamUserDto,
)

@Serializable
class TeamUserDto(val displayName: String)

@Serializable
class NameDto(val name: String)

@Serializable
class ChapterListDto(
    val items: List<ChapterDto>,
    val hasMore: Boolean,
)

@Serializable
class ChapterDto(
    private val id: String,
    private val displayNumber: String,
    private val number: Float,
    private val title: String?,
    private val extendedTitle: String?,
    private val volume: NameDto?,
    private val thumbnailUrl: String?,
    private val publishedAt: String?,
) {
    // The site's chapter rows: the number, then the subtitle
    fun toSChapter(seriesSlug: String) = SChapter(
        url = "/series/$seriesSlug/chapter/id-$id",
        name = listOfNotNull(displayNumber, (extendedTitle?.ifEmpty { null } ?: title)?.takeIf { it != displayNumber }).joinToString(" — "),
        chapterNumber = number,
        // A series can keep two translations of the same chapters apart as volumes ("Eski Versiyon", "Yeni Versiyon")
        scanlators = listOfNotNull(volume?.name),
        dateUpload = Instant.tryParse(publishedAt),
        thumbnail = thumbnailUrl?.let { SChapter.Thumbnail(it) },
    )
}

@Serializable
class ReaderDto(val images: List<String>)

@Serializable
class RelatedDto(val relatedItems: List<SeriesDto>)

@Serializable
class SelectDto(private val children: JsonArray) {
    val options get() = children.options()

    // React elements ["$", "option", key, props], the mapped ones nested in arrays
    private fun JsonArray.options(): List<OptionDto> = if (getOrNull(1)?.let { it is JsonPrimitive && it.content == "option" } == true) {
        listOf(this[3].parseAs())
    } else {
        flatMap { (it as? JsonArray)?.options().orEmpty() }
    }
}

@Serializable
class OptionDto(
    val value: String,
    @SerialName("children") val name: String,
)
