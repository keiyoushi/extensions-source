package eu.kanade.tachiyomi.extension.es.yuriisland

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject

@Serializable
class CatalogDto(
    val works: List<WorkDto>,
    val chapters: List<ChapterDto>,
)

@Serializable
class WorkDto(
    val id: String,
    val title: String,
    @SerialName("original") val altTitle: String,
    private val type: String,
    val status: String,
    val author: String,
    val genres: List<String>,
    private val description: String,
    private val coverId: String,
    val updated: Long,
    val views: Long,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = id,
        title = this@WorkDto.title,
        description = this@WorkDto.description,
        genre = (listOf(type) + genres).joinToString(),
        status = parseStatus(this@WorkDto.status),
        author = this@WorkDto.author,
        thumbnailUrl = "$baseUrl/api/media/$coverId",
    )

    private fun parseStatus(status: String) = when (status.lowercase()) {
        "en emisión" -> SManga.Status.ONGOING
        "finalizada" -> SManga.Status.COMPLETED
        "pausada" -> SManga.Status.ON_HIATUS
        else -> SManga.Status.UNKNOWN
    }
}

@Serializable
class ChapterDto(
    private val id: String,
    val workId: String,
    val number: Float,
    private val title: String,
    private val updated: Long,
    val pages: List<String>,
) {
    fun toSChapter() = SChapter(
        url = id,
        name = title,
        chapterNumber = number,
        dateUpload = updated,
        memo = buildJsonObject {
            put("pages", pages.toJsonElement())
        },
    )
}
