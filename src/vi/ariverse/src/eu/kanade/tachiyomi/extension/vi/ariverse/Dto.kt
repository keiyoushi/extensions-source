package eu.kanade.tachiyomi.extension.vi.ariverse

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jsoup.Jsoup
import kotlin.time.Instant

@Serializable
class StoryListResponse(
    @SerialName("current_page") val currentPage: Int,
    @SerialName("last_page") val lastPage: Int,
    val data: List<Story>,
)

@Serializable
class HotStoryListResponse(
    val data: List<Story>,
)

@Serializable
class StoryDetailResponse(
    val data: Story,
)

@Serializable
class GenreListResponse(
    val data: List<Genre>,
)

@Serializable
class ChapterListResponse(
    val data: ChapterData,
)

@Serializable
class ChapterDetailResponse(
    val data: ChapterDetail,
)

@Serializable
class ApiError(
    val message: String? = null,
)

@Serializable
class Story(
    val slug: String,
    val title: String,
    @SerialName("cover_path") val coverPath: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val description: String? = null,
    val status: String? = null,
    val genres: List<Genre>? = null,
) {
    fun toSManga(imageUrl: String, fullDetails: Boolean = false): SManga = SManga.create().apply {
        url = "/comic/story/$slug"
        title = this@Story.title
        thumbnailUrl = coverPath?.let { imageUrlFor(it, imageUrl) }

        if (fullDetails) {
            author = this@Story.author?.takeUnless { it.isBlank() }
            artist = this@Story.artist?.takeUnless { it.isBlank() }
            description = this@Story.description?.let { htmlToText(it) }
            genres = this@Story.genres?.map { it.name }.orEmpty()
            status = parseStatus(this@Story.status)
            memo = buildJsonObject {
                this@Story.genres?.firstOrNull()?.slug?.let { put("genreSlug", it) }
            }
        }
    }
}

@Serializable
class Genre(
    val name: String,
    val slug: String,
)

@Serializable
class ChapterData(
    val story: StoryInfo,
    val chapters: List<Chapter>,
) {
    fun toSChapters(): List<SChapter> = chapters.map { it.toSChapter(story.slug) }
}

@Serializable
class StoryInfo(
    val slug: String,
)

@Serializable
class Chapter(
    val number: Double,
    val title: String? = null,
    val slug: String,
    @SerialName("published_at") val publishedAt: String? = null,
) {
    fun toSChapter(storySlug: String): SChapter = SChapter.create().apply {
        url = "/comic/story/$storySlug/$slug"
        name = title?.takeUnless { it.isBlank() }
            ?: this@Chapter.number.toString().removeSuffix(".0")
        chapterNumber = this@Chapter.number.toFloat()
        dateUpload = Instant.tryParse(publishedAt)
    }
}

@Serializable
class ChapterDetail(
    val content: List<String>? = null,
    @SerialName("content_locked") val contentLocked: Boolean = false,
    @SerialName("content_gating_message") val contentGatingMessage: String? = null,
)

private fun imageUrlFor(coverPath: String, imageUrl: String): String {
    if (coverPath.startsWith("http://") || coverPath.startsWith("https://")) {
        return coverPath
    }
    return "$imageUrl/${coverPath.replace("\\", "/")}"
}

private fun htmlToText(html: String): String = Jsoup.parseBodyFragment(html).wholeText().trim()

private fun parseStatus(status: String?): SManga.Status = when (status?.lowercase()) {
    "ongoing" -> SManga.Status.ONGOING
    "completed" -> SManga.Status.COMPLETED
    "hiatus" -> SManga.Status.ON_HIATUS
    "cancelled" -> SManga.Status.CANCELLED
    "dropped" -> SManga.Status.DROPPED
    else -> SManga.Status.UNKNOWN
}
