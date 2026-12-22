package eu.kanade.tachiyomi.extension.tr.mikrokosmosfansub

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.Serializable
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd")
private val zone = ZoneId.of("Europe/Istanbul")

@Serializable
class SeriesListDto(
    val data: List<SeriesDto>,
)

@Serializable
class SeriesDto(
    val slug: String,
    val title: String,
    val type: String,
    val status: String? = null,
    val rating: Float = 0f,
    val isDraft: Boolean = false,
    val updatedAt: String? = null,
    private val coverImage: String? = null,
    private val synopsis: String? = null,
    private val genres: List<String> = emptyList(),
    private val author: String? = null,
    private val artist: String? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@SeriesDto.title
        thumbnailUrl = coverImage
        description = synopsis
        author = this@SeriesDto.author
        artist = this@SeriesDto.artist
        genres = (listOf(type) + this@SeriesDto.genres)
        originalLanguage = when (type.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        status = when (this@SeriesDto.status) {
            "Devam Ediyor" -> SManga.Status.ONGOING
            "Tamamlandı" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
    }
}

@Serializable
class ChapterListDto(
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    val id: String,
    val number: Float,
    val publishedDate: String? = null,
    private val title: String,
    private val images: List<String> = emptyList(),
) {
    fun toSChapter(slug: String) = SChapter.create().apply {
        url = "$slug/$id"
        name = title
        chapterNumber = this@ChapterDto.number
        dateUpload = dateFormat.tryParseDate(publishedDate, zone)
    }

    fun toPages() = images.mapIndexed { index, url -> Page(index, imageUrl = url) }
}
