package eu.kanade.tachiyomi.extension.es.dynasty

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class MangaPaginatedResponse(
    private val data: List<MangaDto> = emptyList(),
    private val totalPages: Int = 1,
) {
    fun getMangas() = data
    fun getTotalPages() = totalPages
}

@Serializable
class MangaDto(
    private val id: Int,
    val title: String,
    private val slug: String,
    private val description: String? = null,
    @SerialName("cover_image") private val coverImage: String? = null,
    private val author: String? = null,
    private val artist: String? = null,
    private val status: String? = null,
    val type: String? = null,
    val views: Int? = 0,
    val rating: Float? = 0f,
    @SerialName("updated_at") val updatedAt: String? = null,
) {
    fun toSManga() = SManga.create().apply {
        title = this@MangaDto.title
        url = "$id|$slug"
        thumbnailUrl = coverImage
        description = this@MangaDto.description
        author = this@MangaDto.author?.takeIf { it.isNotBlank() }
        artist = this@MangaDto.artist?.takeIf { it.isNotBlank() }
        genres = listOfNotNull(this@MangaDto.type?.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() })
        status = when (this@MangaDto.status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
    }
}

@Serializable
class ChapterPaginatedResponse(
    private val chapters: List<ChapterDto> = emptyList(),
    private val totalPages: Int = 1,
) {
    fun getChapters() = chapters
    fun getTotalPages() = totalPages
}

@Serializable
class ChapterDto(
    private val id: Int,
    private val number: Float? = null,
    private val title: String? = null,
    @SerialName("created_at") private val createdAt: String? = null,
) {
    fun toSChapter() = SChapter.create().apply {
        name = buildString {
            if (this@ChapterDto.number != null) append("Capítulo ${this@ChapterDto.number.toString().removeSuffix(".0")}")
            if (!title.isNullOrBlank() && title != "null") {
                if (isNotEmpty()) append(" - ")
                append(title)
            }
        }
        if (name.isEmpty()) name = "Capítulo"
        url = id.toString()
        dateUpload = Instant.tryParse(createdAt)
    }
}

@Serializable
class PageDto(
    @SerialName("image_url") private val imageUrl: String,
) {
    fun getUrl() = imageUrl
}
