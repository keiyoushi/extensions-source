package eu.kanade.tachiyomi.extension.vi.lavibitwindroom

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class SeriesDto(
    private val slug: String,
    private val title: String,
    @SerialName("cover_url") private val coverUrl: String?,
    private val author: String?,
    private val description: String?,
    private val status: String?,
    private val tags: List<String>?,
    @SerialName("total_views") private val totalViews: Long?,
    @SerialName("total_likes") private val totalLikes: Long?,
    @SerialName("updated_at") private val updatedAt: String?,
    private val chapters: List<ChapterDto> = emptyList(),
) {
    fun toSManga() = SManga(
        url = slug,
        title = title,
        thumbnailUrl = coverUrl,
    )

    fun toSMangaDetails(): SManga {
        val tagList = tags.orEmpty()
        return SManga(
            url = slug,
            title = title,
            thumbnailUrl = coverUrl,
            author = author,
            genres = tagList,
            originalLanguage = tagList.firstNotNullOfOrNull { comicTypeLanguage(it) }
                ?: tagList.firstNotNullOfOrNull { tagLanguage(it) },
            contentRating = if (isAdult(tagList)) SManga.ContentRating.Adults else null,
            description = MarkdownDescription.Builder()
                .description(description)
                .build(),
            status = when (status?.lowercase()) {
                "đang ra", "đang tiến hành" -> SManga.Status.ONGOING
                "hoàn thành" -> SManga.Status.COMPLETED
                "tạm ngưng" -> SManga.Status.ON_HIATUS
                "drop", "đã drop" -> SManga.Status.DROPPED
                "sắp ra mắt" -> SManga.Status.UPCOMING
                else -> SManga.Status.UNKNOWN
            },
            stats = SManga.Stats(
                views = totalViews,
                likes = totalLikes,
            ),
            extraInfo = listOfNotNull(
                updatedAt?.substringBefore('T')?.takeIf { it.isNotBlank() }
                    ?.let { SManga.ExtraInfo("Cập nhật", it) },
            ),
        )
    }

    private fun tagLanguage(tag: String): String? = when {
        tag.contains("manga", ignoreCase = true) -> "ja"
        tag.contains("manhwa", ignoreCase = true) || tag.contains("webtoon", ignoreCase = true) -> "ko"
        tag.contains("manhua", ignoreCase = true) -> "zh"
        else -> null
    }

    private fun isAdult(tagList: List<String>): Boolean = tagList.any {
        val lower = it.lowercase()
        "19+" in lower || "18+" in lower || "smut" in lower || "nsfw" in lower || "adult" in lower
    } || title.contains("[19+]") || title.contains("[18+]")

    fun toChapterList(): List<SChapter> = chapters.map { it.toSChapter(slug) }
}

@Serializable
class ChapterDto(
    private val id: Int,
    @SerialName("chapter_number") val chapterNumber: Double,
    private val title: String?,
    private val views: Long?,
    @SerialName("created_at") private val createdAt: String?,
    @SerialName("is_locked") private val isLocked: Boolean = false,
) {
    fun toSChapter(slug: String): SChapter {
        val numberString = chapterNumber.toString().removeSuffix(".0")
        val chapterName = buildString {
            append("Chapter $numberString")
            title?.takeIf { it.isNotBlank() }?.let { append(": $it") }
        }
        return SChapter(
            url = id.toString(),
            name = chapterName,
            number = chapterNumber,
            dateUpload = Instant.tryParse(createdAt),
            contentAccess = if (isLocked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
            stats = SChapter.Stats(views = views),
            memo = buildJsonObject {
                put("slug", slug)
                put("chapter_number", numberString)
            },
        )
    }
}

@Serializable
class PageDto(
    @SerialName("image_url") val imageUrl: String,
)

@Serializable
class TagListDto(
    val tags: List<String> = emptyList(),
)
