package eu.kanade.tachiyomi.extension.all.pandachaika

import keiyoushi.source.model.SManga
import keiyoushi.source.model.UpdateStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

val dateReformat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMM yyyy HH:mm (z)", Locale.ENGLISH)
fun filterTagList(include: String = "", exclude: List<String> = emptyList(), tags: List<String>): List<String> = tags.filter { it.startsWith("$include:") && exclude.none { substring -> it.startsWith("$substring:") } }
    .map {
        it.substringAfter(":").replace("_", " ").split(" ").joinToString(" ") { s ->
            s.replaceFirstChar { sr ->
                if (sr.isLowerCase()) sr.titlecase(Locale.getDefault()) else sr.toString()
            }
        }
    }
fun filterTags(include: String = "", exclude: List<String> = emptyList(), tags: List<String>): String? = filterTagList(include, exclude, tags).joinToString().takeIf { it.isNotBlank() }
fun getReadableSize(bytes: Double): String = when {
    bytes >= 300 * 1000 * 1000 -> "${"%.2f".format(bytes / (1000.0 * 1000.0 * 1000.0))} GB"
    bytes >= 100 * 1000 -> "${"%.2f".format(bytes / (1000.0 * 1000.0))} MB"
    bytes >= 1000 -> "${"%.2f".format(bytes / (1000.0))} kB"
    else -> "$bytes B"
}

@Serializable
class Archive(
    val download: String,
    val posted: Long,
    val title: String,
)

@Serializable
class LongArchive(
    private val thumbnail: String,
    private val title: String,
    val id: Int,
    private val posted: Long?,
    @SerialName("public_date") private val publicDate: Long?,
    private val filecount: Int,
    private val filesize: Double,
    private val tags: List<String>,
    @SerialName("title_jpn") private val titleJpn: String?,
    private val uploader: String? = null,
) {
    fun toSManga() = SManga.create().apply {
        val groups = filterTags("group", tags = tags)
        val artists = filterTags("artist", tags = tags)
        val publishers = filterTags("publisher", tags = tags)
        val characters = filterTags("character", tags = tags)
        val male = filterTagList("male", tags = tags)
        val female = filterTagList("female", tags = tags)
        val others = filterTagList(exclude = listOf("female", "male", "artist", "publisher", "group", "parody"), tags = tags)
        val parodies = filterTags("parody", tags = tags)
        var appended = false

        url = id.toString()
        title = this@LongArchive.title
        thumbnailUrl = thumbnail
        author = groups ?: artists
        artist = artists
        genres = male + female + others
        description = buildString {
            append("Uploader: ", uploader?.ifEmpty { null } ?: "Anonymous", "\n")
            publishers?.let {
                append("Publishers: ", it, "\n")
            }
            append("\n")

            parodies?.let {
                append("Parodies: ", it, "\n")
                appended = true
            }
            characters?.let {
                append("Characters: ", it, "\n")
                appended = true
            }
            if (appended) append("\n")

            if (male.isNotEmpty()) append("Male tags: ", male.joinToString(), "\n\n")
            if (female.isNotEmpty()) append("Female tags: ", female.joinToString(), "\n\n")
            if (others.isNotEmpty()) append("Other tags: ", others.joinToString(), "\n\n")

            titleJpn?.takeIf { it.isNotEmpty() }?.let { append("Japanese Title: ", it, "\n") }
            append("Pages: ", filecount, "\n")
            append("File Size: ", getReadableSize(filesize), "\n")

            publicDate?.let {
                append("Public Date: ", dateReformat.format(Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault())), "\n")
            }
            posted?.let {
                append("Posted: ", dateReformat.format(Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault())), "\n")
            }
        }
        status = SManga.Status.COMPLETED
        updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE
        initialized = true
    }
}

@Serializable
class ArchiveResponse(
    val archives: List<LongArchive>,
    @SerialName("has_next") val hasNext: Boolean,
)

@Serializable
class ImageRequest(
    val url: String,
    val name: String,
    val offset: Long,
    val compressedSize: Long,
    val method: Int,
)
