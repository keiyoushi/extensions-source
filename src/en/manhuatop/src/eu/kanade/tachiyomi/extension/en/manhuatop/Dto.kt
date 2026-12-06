package eu.kanade.tachiyomi.extension.en.manhuatop

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class DiscoveryDto(
    val items: List<CardDto>,
    val hasMore: Boolean,
)

@Serializable
class CardDto(
    private val title: String,
    private val path: String,
    private val thumbnail: String?,
    private val status: String?,
) {
    fun toSManga() = SManga.create().apply {
        url = path
        title = this@CardDto.title
        thumbnailUrl = thumbnail
        status = when (this@CardDto.status) {
            "on-going" -> SManga.Status.ONGOING
            "end" -> SManga.Status.COMPLETED
            "on-hold" -> SManga.Status.ON_HIATUS
            "canceled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }
}

@Serializable
class ChaptersDto(
    val items: List<ChapterDto>,
    val total: Int,
)

@Serializable
class ChapterDto(
    private val slug: String,
    private val title: String,
    private val extra: String?,
    private val date: String?,
    val path: String?,
) {
    fun toSChapter(mangaPath: String) = SChapter.create().apply {
        url = slug
        name = listOfNotNull(title, extra?.takeIf(String::isNotBlank)).joinToString(" - ")
        dateUpload = Instant.tryParse(date)
        memo = buildJsonObject { put(MANGA_PATH, mangaPath) }
    }
}

@Serializable
class ContentDto(
    val images: List<ImageDto>,
)

@Serializable
class ImageDto(
    val url: String,
)

@Serializable
class GenresDto(
    val terms: List<TermDto>,
    val hasMore: Boolean,
)

@Serializable
class TermDto(
    val id: String,
    val name: String,
    val count: Int,
)

const val MANGA_PATH = "mangaPath"
