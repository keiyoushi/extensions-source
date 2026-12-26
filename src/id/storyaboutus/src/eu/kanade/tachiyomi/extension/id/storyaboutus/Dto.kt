package eu.kanade.tachiyomi.extension.id.storyaboutus

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class MangaDto(
    private val id: String,
    val title: String,
    private val summary: String,
    val status: String,
    private val cover: String,
    val chapters: List<ChapterDto> = emptyList(),
) {
    fun toSManga() = SManga(
        url = id,
        title = title,
        thumbnailUrl = cover,
        status = when (status) {
            "ongoing" -> SManga.Status.ONGOING
            "end" -> SManga.Status.COMPLETED
            "end-season", "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        description = MarkdownDescription.Builder().description(summary).build(),
    )
}

@Serializable
class ChapterDto(
    val number: Double,
    private val key: String,
    private val label: String? = null,
    @SerialName("uploaded_at") private val uploadedAt: Long = 0L,
) {
    fun toSChapter() = SChapter(
        url = key,
        name = label ?: "Chapter ${number.toString().removeSuffix(".0")}",
        number = number,
        dateUpload = uploadedAt,
    )
}
