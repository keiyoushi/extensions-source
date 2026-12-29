package eu.kanade.tachiyomi.extension.all.cubari

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.string
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.time.Duration.Companion.seconds

@Serializable
class HistoryEntryDto(
    private val title: String,
    private val url: String,
    val pinned: Boolean,
    private val artist: String?,
    private val author: String?,
    private val description: String?,
    private val coverUrl: String?,
    private val cover: String?,
) {
    fun matches(query: String) = title.contains(query, true)

    fun toSManga() = createManga(title, artist, author, description, coverUrl ?: cover, url)
}

@Serializable
class SeriesDto(
    private val title: String,
    private val artist: String?,
    private val author: String?,
    private val description: String?,
    private val coverUrl: String?,
    private val cover: String?,
    private val groups: Map<String, String>,
    val chapters: Map<String, ChapterDto>,
) {
    fun toSManga(url: String) = createManga(title, artist, author, description, coverUrl ?: cover, url)

    fun toSChapters(mangaUrl: String): List<SChapter> = chapters.entries
        .sortedByDescending { it.key.toDoubleOrNull() }
        .flatMap { (number, chapter) -> chapter.toSChapters(number, groups, mangaUrl) }
}

@Serializable
class ChapterDto(
    private val volume: JsonPrimitive,
    private val title: String?,
    val groups: Map<String, JsonElement>,
    @SerialName("release_date") private val releaseDate: Map<String, JsonPrimitive>?,
) {
    fun toSChapters(number: String, groupNames: Map<String, String>, mangaUrl: String): List<SChapter> {
        val volumeText = volume.content.removePrefix("Volume ").takeIf { it !in UNSPECIFIED_VOLUMES }

        return groups.map { (group, pages) ->
            SChapter(
                url = if (pages is JsonArray) "$mangaUrl/$number/$group" else pages.pageSrc(),
                name = buildString {
                    if (volumeText != null) append("Vol.$volumeText ")
                    append("Ch.$number")
                    if (!title.isNullOrBlank()) append(" - $title")
                },
                volume = volumeText?.toIntOrNull(),
                number = number.toDoubleOrNull() ?: Double.NaN,
                scanlators = listOfNotNull(groupNames[group]?.ifEmpty { null }),
                dateUpload = releaseDate?.get(group)?.doubleOrNull?.seconds?.inWholeMilliseconds ?: 0L,
            )
        }
    }
}

fun JsonElement.pageSrc(): String = if (this is JsonObject) {
    this["src"]!!.string
} else {
    string
}

private fun createManga(
    title: String,
    artist: String?,
    author: String?,
    description: String?,
    cover: String?,
    url: String,
): SManga {
    val text = description.orEmpty()

    return SManga(
        url = url,
        title = title,
        thumbnailUrl = cover,
        artist = artist,
        author = author,
        status = parseStatus(text),
        description = MarkdownDescription.Builder()
            .markdown(text.substringBefore(TAGS_LABEL).replace(STATUS_LINE, ""))
            .build(),
        genres = parseTags(text),
    )
}

private fun parseStatus(description: String): SManga.Status {
    val status = STATUS_LINE.find(description)?.destructured?.let { (value) -> value.trim().lowercase() }
    return when (status) {
        "ongoing" -> SManga.Status.ONGOING
        "completed" -> SManga.Status.COMPLETED
        "cancelled" -> SManga.Status.CANCELLED
        else -> SManga.Status.UNKNOWN
    }
}

private fun parseTags(description: String): List<String> = description
    .substringAfter(TAGS_LABEL, "")
    .substringBefore('\n')
    .split(",")
    .map { it.trim() }
    .filter { it.isNotEmpty() }

private const val TAGS_LABEL = "Tags: "

// Some gists write one next to the tags
private val STATUS_LINE = Regex("""^Status: *(.+)$\R*""", RegexOption.MULTILINE)

private val UNSPECIFIED_VOLUMES = setOf("Uncategorized", "NA", "null", "")
