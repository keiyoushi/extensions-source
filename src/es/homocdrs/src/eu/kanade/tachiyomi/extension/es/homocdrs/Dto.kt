package eu.kanade.tachiyomi.extension.es.homocdrs

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.UpdateStrategy
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jsoup.parser.Parser
import kotlin.time.Instant

@Serializable
internal class SeriesDto(
    val id: String,
    val title: String,
    @SerialName("alt_title") val altTitle: String = "",
    private val type: String = "",
    private val author: String = "",
    private val artist: String = "",
    private val status: String = "",
    @SerialName("release_year") private val releaseYear: Int?,
    val genres: List<String> = emptyList(),
    @SerialName("cover_url") private val coverUrl: String = "",
    private val synopsis: String = "",
    @SerialName("warning_text") private val warningText: String = "",
    @SerialName("series_editorial") val editorial: EditorialDto?,
) {
    fun toSManga(imageOrigin: String) = SManga.create().apply {
        url = id
        title = Parser.unescapeEntities(this@SeriesDto.title, false).trim()
        author = this@SeriesDto.author.split(" / ").map(String::trim).filter(String::isNotEmpty).distinct().joinToString().ifEmpty { null }
        artist = this@SeriesDto.artist.takeIf(String::isNotBlank)
        thumbnail_url = coverUrl.takeIf(String::isNotBlank)?.toMediaUrl(imageOrigin)
        genre = (listOfNotNull(type.takeIf(String::isNotBlank)?.replaceFirstChar(Char::titlecase)) + genres)
            .distinct().joinToString()
        description = MarkdownDescription.Builder()
            .description(synopsis)
            .altTitles(listOf(altTitle).filter { it.isNotBlank() && it != title })
            .field("Año", releaseYear?.toString())
            .field("Editorial", editorial?.profile?.publisher?.takeIf(String::isNotBlank))
            .field("Advertencia", warningText.takeIf(String::isNotBlank))
            .build()
        status = when (this@SeriesDto.status) {
            "Finalizado" -> SManga.COMPLETED
            "Próximamente" -> SManga.UNKNOWN
            else -> SManga.ONGOING
        }
        if (type == "oneshot") update_strategy = UpdateStrategy.ONLY_FETCH_ONCE
    }
}

@Serializable
internal class ChapterDto(
    private val id: String,
    @SerialName("series_id") val seriesId: String,
    val number: Double,
    private val title: String = "",
    @SerialName("publish_at") private val publishAt: String?,
    @SerialName("created_at") private val createdAt: String,
) {
    val date get() = Instant.tryParse(publishAt ?: createdAt)

    fun toSChapter(volume: Int?) = SChapter.create().apply {
        val displayNumber = number.toString().removeSuffix(".0")
        url = id
        memo = buildJsonObject { put("path", "/leer/$seriesId/$displayNumber") }
        name = buildString {
            if (volume != null) append("Vol. $volume · ")
            append(title.ifBlank { "Capítulo $displayNumber" })
        }
        chapter_number = number.toFloat()
        date_upload = date
    }
}

@Serializable
internal class PageDto(@SerialName("image_url") val imageUrl: String)

@Serializable
internal class EditorialDto(val profile: EditorialProfileDto?, private val volumes: List<VolumeDto>?) {
    private val orderedVolumes = volumes.orEmpty().filter { it.number > 0 }.distinctBy { it.number }.sortedBy { it.number }

    fun volumeFor(chapter: Double): Int? = (
        orderedVolumes.firstOrNull { chapter in it.chapterNumbers }
            ?: orderedVolumes.firstOrNull { it.includes(chapter) }
        )?.number
}

@Serializable
internal class EditorialProfileDto(val publisher: String?)

@Serializable
internal class VolumeDto(
    val number: Int,
    val chapterNumbers: List<Double> = emptyList(),
    private val chapterFrom: Double?,
    private val chapterTo: Double?,
    private val excludedChapterNumbers: List<Double> = emptyList(),
) {
    fun includes(chapter: Double) = chapterFrom != null && chapterTo != null &&
        chapter in chapterFrom..chapterTo && chapter !in excludedChapterNumbers
}

// The site serves its R2 bucket through the img. subdomain; other origins are left as stored
internal fun String.toMediaUrl(imageOrigin: String): String {
    val r2Origin = "https://pub-3a1dddd315de495ba2d6c9a173eba726.r2.dev"
    return if (startsWith("$r2Origin/")) imageOrigin + removePrefix(r2Origin) else this
}
