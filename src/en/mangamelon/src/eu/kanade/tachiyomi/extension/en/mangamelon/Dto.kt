package eu.kanade.tachiyomi.extension.en.mangamelon

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

// Chapter URLs only carry the chapter id; the manga id is kept in the chapter memo.
const val MANGA_ID_MEMO = "mangaId"

// ================================ Requests ================================

@Serializable
class MangaListRequest(
    val search: String = "",
    val genre: String = "",
    val lang: String = "en",
    val sort: String = "popular",
    val includeNsfw: Boolean = true,
    val limit: Int = 36,
    val skip: Int = 0,
)

@Serializable
class MangaGetRequest(
    val target: String,
    val withReviews: Boolean = false,
)

@Serializable
class ChapterListRequest(
    val target: String,
    val status: Int = 0,
    val limit: Int = 1000,
    val skip: Int = 0,
    val pending: String = "",
    val force: Boolean = true,
)

@Serializable
class ChapterGetRequest(
    val target: String,
    val all: Boolean = true,
)

// ================================ Responses ================================

@Serializable
class MangaListResponse(
    val list: List<MangaDto>,
    val total: Long = -1,
)

@Serializable
class MangaGetResponse(
    val manga: MangaDto,
)

@Serializable
class ChapterListResponse(
    val chapters: List<ChapterDto> = emptyList(),
)

@Serializable
class ChapterGetResponse(
    val chapter: ChapterDto,
)

@Serializable
class MangaDto(
    private val id: String,
    private val title: String,
    private val cover: String? = null,
    private val desc: String? = null,
    private val status: String? = null,
    private val authors: String? = null,
    private val genres: List<String> = emptyList(),
) {
    fun toSManga(): SManga = SManga.create().apply {
        url = this@MangaDto.id
        this.title = this@MangaDto.title
        thumbnailUrl = this@MangaDto.cover.orEmpty()
        description = this@MangaDto.desc
        author = this@MangaDto.authors
        genre = this@MangaDto.genres.joinToString()
        status = this@MangaDto.status.toMangaStatus()
    }
}

@Serializable
class ChapterDto(
    private val id: String,
    private val title: String,
    val seq: Int = 0,
    private val updated: String? = null,
    val pages: List<PageDto> = emptyList(),
) {
    fun toSChapter(mangaId: String): SChapter = SChapter.create().apply {
        name = this@ChapterDto.title
        url = this@ChapterDto.id
        memo = buildJsonObject { put(MANGA_ID_MEMO, mangaId) }
        dateUpload = this@ChapterDto.updated
            ?.takeUnless { it.startsWith("0001-") }
            ?.let { Instant.tryParse(it) }
            ?: 0L
    }
}

@Serializable
class PageDto(
    val url: String,
    val seq: Int = 0,
)

private fun String?.toMangaStatus(): SManga.Status = when (this?.lowercase()) {
    "ongoing" -> SManga.Status.ONGOING
    "completed" -> SManga.Status.COMPLETED
    "licensed" -> SManga.Status.LICENSED
    "on hiatus", "hiatus" -> SManga.Status.ON_HIATUS
    "cancelled", "canceled" -> SManga.Status.CANCELLED
    else -> SManga.Status.UNKNOWN
}
