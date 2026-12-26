package eu.kanade.tachiyomi.extension.vi.goctruyentranhvui

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
class ResultDto<T>(
    val result: T?,
    val status: Boolean?,
    val errorCode: Int?,
    private val messages: ErrorMessagesDto?,
) {
    val errorMessage: String? get() = messages?.messages?.firstOrNull()
}

@Serializable
class ErrorMessagesDto(
    val messages: List<String>?,
)

@Serializable
class CategoryDto(
    private val id: String,
    private val name: String,
) {
    fun toOption() = Option(name, id)
}

@Serializable
class ChapterDto(
    private val comicId: String,
    private val numberChapter: String,
    private val updateTime: Long,
    private val viewCount: Long?,
    private val translationTeam: String?,
) {
    fun toSChapter(slug: String): SChapter = SChapter(
        url = "/truyen/$slug/chuong-$numberChapter",
        name = numberChapter,
        dateUpload = updateTime,
        memo = buildJsonObject {
            put("comicId", comicId)
        },
    ).apply {
        number = this@ChapterDto.numberChapter.toDoubleOrNull() ?: Double.NaN
        scanlators = translationTeam?.split(",", "/")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        stats = SChapter.Stats(views = viewCount)
    }
}

@Serializable
class ChapterListDto(
    val chapters: List<ChapterDto>,
)

@Serializable
class ListingDto(
    val next: Boolean,
    val data: List<MangaDto>,
)

@Serializable
class MangaDto(
    private val id: String,
    private val name: String,
    private val description: String,
    private val statusCode: String,
    private val photo: String,
    private val nameEn: String,
    private val author: String,
    private val category: List<String>?,
) {
    fun toSManga(baseUrl: String): SManga = SManga(
        url = "$id:$nameEn",
        title = name,
        thumbnailUrl = baseUrl + photo,
        author = author,
        description = description,
        genres = category.orEmpty(),
        status = when (statusCode) {
            "PRG" -> SManga.Status.ONGOING
            "END" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        },
        initialized = true,
    )
}

@Serializable
class WebViewResultDto(
    val needLogin: Boolean = false,
    val urls: List<String> = emptyList(),
    val done: Boolean = false,
    val pageHeight: Int = 0,
)
