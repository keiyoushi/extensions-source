package eu.kanade.tachiyomi.extension.en.toonkotsu

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class BrowseDto(val result: BrowseResultDto?)

@Serializable
class BrowseResultDto(
    val items: List<MangaDto>,
    private val page: Int,
    private val pages: Int,
) {
    // `page` counts from 0
    val hasNextPage get() = page + 1 < pages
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
    private val demographic: String?,
    private val tagNames: List<String> = emptyList(),
    // An object on listing cards, a reference to the cover's on the series page
    private val editions: JsonElement?,
) {
    fun genres() = listOfNotNull(demographic?.replaceFirstChar(Char::uppercase)) + tagNames

    // The site's covers setting: English edition by default, else the original's
    private fun coverFile(english: Boolean, editions: EditionsDto?): String? {
        val englishEdition = editions?.e?.let { "ed-e-$it.webp" }
        val originalEdition = editions?.o?.let { "ed-o-$it.webp" }
        return (if (english) englishEdition ?: originalEdition else originalEdition ?: englishEdition) ?: cover
    }

    fun toSManga(
        baseUrl: String,
        englishCovers: Boolean,
        editions: EditionsDto? = (this.editions as? JsonObject)?.parseAs(),
    ) = SManga(
        url = id,
        title = title,
        thumbnailUrl = coverFile(englishCovers, editions)?.let { "$baseUrl/api/cover/$id/$it" },
        author = authors.joinToString().ifEmpty { null },
        artist = artists.joinToString().ifEmpty { null },
        genre = genres().joinToString().ifEmpty { null },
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
class EditionsDto(val e: String?, val o: String?)

@Serializable
class CoverDto(val editions: EditionsDto?)

@Serializable
class MangaPageDto(
    val manga: MangaDto,
    val groups: List<RelatedGroupDto> = emptyList(),
)

@Serializable
class RelatedGroupDto(val items: List<RelatedItemDto>)

@Serializable
class RelatedItemDto(val manga: MangaDto)

@Serializable
class DescriptionDto(val text: String)

@Serializable
class TagListDto(val tags: List<TagDto>)

@Serializable
class TagDto(val name: String, val spoiler: Boolean)

@Serializable
class LdScriptDto(@SerialName("dangerouslySetInnerHTML") val content: LdContentDto)

@Serializable
class LdContentDto(@SerialName("__html") val json: String)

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
    private val pages: Int,
    private val date: String?,
    private val groups: List<String> = emptyList(),
    private val also: List<String> = emptyList(),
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
        chapterNumber = number?.toFloatOrNull() ?: -1f,
        scanlator = groups.joinToString(" · ").ifEmpty { null },
        dateUpload = Instant.tryParse(date),
        memo = buildJsonObject { put("pages", pages) },
    )

    // Uploads the site's list and reader leave out; their group and page count come from their own reader page
    fun otherUploads() = also.map { id ->
        SChapter(
            url = id,
            name = name,
            chapterNumber = number?.toFloatOrNull() ?: -1f,
            scanlator = "Another upload",
        )
    }
}

@Serializable
class ReaderChapterDto(val pages: Int)

@Serializable
class TagsDto(val tags: List<FilterTagDto>)

@Serializable
class FilterTagDto(val id: String, val name: String, val group: String)
