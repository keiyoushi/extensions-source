package eu.kanade.tachiyomi.extension.fr.ortegascans

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class SeriesResponse(
    val data: List<SeriesDto>,
    val hasMore: Boolean,
)

@Serializable
class SeriesDto(
    val id: String,
    val title: String,
    val slug: String,
    val coverImage: String? = null,
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = slug
        memo = buildJsonObject { put("id", id) }
        title = this@SeriesDto.title
        thumbnailUrl = "$baseUrl/api/covers/$slug.webp"
    }
}

@Serializable
class MangaDetailsDataDto(
    val manga: MangaDto,
)

@Serializable
class MangaDto(
    val id: String,
    val title: String,
    val slug: String,
    val description: String? = null,
    val coverImage: String? = null,
    val status: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val alternativeNames: String? = null,
    val categories: List<String> = emptyList(),
    val chapters: List<ChapterDto> = emptyList(),
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = slug
        memo = buildJsonObject { put("id", id) }
        title = this@MangaDto.title
        thumbnailUrl = "$baseUrl/api/covers/$slug.webp"
        description = listOfNotNull(
            this@MangaDto.description,
            this@MangaDto.alternativeNames?.let { "Noms alternatifs : $it" },
        ).joinToString("\n\n")
        author = this@MangaDto.author
        artist = this@MangaDto.artist
        status = parseStatus(this@MangaDto.status)
        genre = categories.joinToString()
    }
}

@Serializable
class ChapterDto(
    val id: String,
    val number: Float,
    val title: String? = null,
    val isPremium: Boolean = false,
    val createdAt: String,
) {
    fun toSChapter(mangaSlug: String) = SChapter.create().apply {
        val chapterNumber = this@ChapterDto.number.toString().removeSuffix(".0")

        url = id
        memo = buildJsonObject {
            put("mangaSlug", mangaSlug)
            put("number", chapterNumber)
        }
        name = buildString {
            if (isPremium) append("🔒 ")
            append("Chapitre ")
            append(chapterNumber)
            if (title != null) {
                append(" - ")
                append(title)
            }
        }
        this.chapterNumber = this@ChapterDto.number
        dateUpload = Instant.tryParse(createdAt.removePrefix($$"$D"))
    }
}

@Serializable
class PageListDto(
    val images: List<ImageDto>,
)

@Serializable
class ImageDto(
    val index: Int,
    val url: String,
)

private fun parseStatus(status: String?): SManga.Status = when (status?.lowercase()) {
    "en cours", "ongoing" -> SManga.Status.ONGOING
    "terminé", "complete" -> SManga.Status.COMPLETED
    "en pause", "on hold" -> SManga.Status.ON_HIATUS
    "annulé", "canceled" -> SManga.Status.CANCELLED
    else -> SManga.Status.UNKNOWN
}
