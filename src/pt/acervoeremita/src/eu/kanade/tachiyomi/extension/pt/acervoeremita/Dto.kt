package eu.kanade.tachiyomi.extension.pt.acervoeremita

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class ExploreDto(
    val categories: List<CategoryDto>,
    val works: List<WorkDto>,
    val pagination: WorkPaginationDto,
)

@Serializable
class CategoryDto(
    val name: String,
    val slug: String,
)

@Serializable
class WorkDto(
    private val title: String,
    private val slug: String,
    private val coverUrl: String?,
) {
    fun toSManga() = SManga(
        url = slug,
        title = title,
        thumbnailUrl = coverUrl,
    )
}

@Serializable
class WorkPaginationDto(val hasNext: Boolean)

@Serializable
class ChapterListDto(
    val chapters: List<ChapterDto>,
    val pagination: ChapterPaginationDto,
)

@Serializable
class ChapterDto(
    private val chapterId: Long,
    private val chapterNumber: String,
    private val name: String,
    private val releasedAt: String?,
) {
    fun toSChapter(workSlug: String) = SChapter(
        url = chapterId.toString(),
        name = name,
        number = chapterNumber.toDouble(),
        dateUpload = Instant.tryParse(releasedAt),
        memo = buildJsonObject { put("slug", workSlug) },
    )
}

@Serializable
class ChapterPaginationDto(val nextCursor: String?)

@Serializable
class ReaderDto(val pages: List<ImageDto>)

@Serializable
class ImageDto(val imageUrl: String)
