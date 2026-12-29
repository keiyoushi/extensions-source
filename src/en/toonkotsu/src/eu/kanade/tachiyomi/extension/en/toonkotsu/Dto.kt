package eu.kanade.tachiyomi.extension.en.toonkotsu

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.format.DateTimeFormatter
import kotlin.time.Instant

private val DATE_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE

// The site serves the first 250 pages of a listing
private const val MAX_PAGES = 250

@Serializable
class MangaListDto(
    val items: List<MangaDto>,
    private val page: Int,
    private val pages: Int,
) {
    // `page` counts from 0
    val hasNextPage get() = page + 1 < minOf(pages, MAX_PAGES)
}

@Serializable
class MangaDto(
    private val id: String,
    private val title: String,
    val altTitle: String?,
    val native: String?,
    private val cover: String?,
    private val status: String?,
    val year: Int?,
    val rating: Double?,
    private val authors: List<String> = emptyList(),
    private val artists: List<String> = emptyList(),
    private val originalLanguage: String?,
    private val demographic: String?,
    private val follows: Long?,
    // Only sent when true
    private val suggestive: Boolean = false,
    private val adult: Boolean = false,
    @SerialName("porn") private val pornographic: Boolean = false,
    private val tagNames: List<String> = emptyList(),
    private val editions: EditionsDto?,
) {
    fun genres() = listOfNotNull(demographic?.replaceFirstChar(Char::uppercase)) + tagNames

    // The site's covers setting: English edition by default, else the original's
    private fun coverFile(english: Boolean): String? {
        val englishEdition = editions?.english?.let { "ed-e-$it.webp" }
        val originalEdition = editions?.original?.let { "ed-o-$it.webp" }
        return (if (english) englishEdition ?: originalEdition else originalEdition ?: englishEdition) ?: cover
    }

    fun toSManga(imageUrl: String, englishCovers: Boolean) = SManga(
        url = id,
        title = title,
        thumbnailUrl = coverFile(englishCovers)?.let { "$imageUrl/api/cover/$id/$it" },
        author = authors.joinToString().ifEmpty { null },
        artist = artists.joinToString().ifEmpty { null },
        genres = genres(),
        originalLanguage = originalLanguage?.ifEmpty { null },
        contentRating = when {
            pornographic -> SManga.ContentRating.Adults
            adult -> SManga.ContentRating.Mature
            suggestive -> SManga.ContentRating.Teen
            else -> SManga.ContentRating.Everyone
        },
        stats = SManga.Stats(followers = follows),
        status = when (status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
    )
}

@Serializable
class EditionsDto(
    @SerialName("e") val english: String?,
    @SerialName("o") val original: String?,
)

@Serializable
class DescriptionDto(val text: String)

@Serializable
class TagListDto(val tags: List<TagDto>)

@Serializable
class TagDto(val name: String, val spoiler: Boolean)

@Serializable
class LdJsonDto(val alternateName: List<String> = emptyList())

@Serializable
class ChaptersDto(
    val chapters: List<ChapterDto>,
    val numbersReset: Boolean = false,
)

@Serializable
class ChapterLikesDto(val likes: Map<String, Int> = emptyMap())

@Serializable
class ChapterDto(
    val id: String,
    private val volume: JsonPrimitive?,
    val number: String?,
    private val title: String?,
    val pages: Int,
    private val date: String?,
    private val groups: List<String> = emptyList(),
    // Uploads the site's list leaves out
    val alt: Boolean = false,
) {
    // The site's key for one chapter: volume and number when numbering restarts, a number, else the title or id
    fun key(numbersReset: Boolean): String = when {
        numbersReset -> "${volume?.content.orEmpty()}|${number.orEmpty()}"
        else -> number ?: "one:${title ?: id}"
    }

    fun isFromGroup(name: String) = groups.any { it.contains(name, ignoreCase = true) }

    // Site's row label, with the volume its list shows as a header
    private val name get() = when (number) {
        null -> title ?: "Oneshot"
        else -> listOfNotNull(volume?.let { "Vol. ${it.content}" }, "Ch. $number").joinToString(" ") + (title?.let { ": $it" } ?: "")
    }

    fun toSChapter() = SChapter(
        url = id,
        name = name,
        volume = volume?.content?.toIntOrNull(),
        number = number?.toDoubleOrNull() ?: Double.NaN,
        scanlators = groups,
        // A timestamp, or a plain date on some uploads
        dateUpload = if (date?.length == 10) DATE_FORMAT.tryParseDate(date) else Instant.tryParse(date),
        memo = buildJsonObject { put("pages", pages) },
    )
}

@Serializable
class TagsDto(val tags: List<FilterTagDto>)

@Serializable
class FilterTagDto(val id: String, val name: String, val group: String)
