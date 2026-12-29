package eu.kanade.tachiyomi.extension.vi.ariverse

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.escapeMarkdown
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
    val message: String?,
)

@Serializable
class Story(
    val slug: String,
    val title: String,
    @SerialName("cover_path") val coverPath: String?,
    @SerialName("title_alt") val titleAlt: String?,
    @SerialName("credit_banner_path") val creditBannerPath: String?,
    val author: String?,
    val artist: String?,
    val description: String?,
    val status: String?,
    @SerialName("is_18_plus") val is18Plus: Boolean = false,
    @SerialName("views_count") val viewsCount: Long?,
    @SerialName("followers_count") val followersCount: Long?,
    val team: Team?,
    @SerialName("collab_teams") val collabTeams: List<Team>?,
    val genres: List<Genre>?,
) {
    fun teamNames(): List<String> = (listOfNotNull(team?.name) + collabTeams.orEmpty().mapNotNull { it.name })
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()

    private fun altTitles(): List<String> = titleAlt?.split("/").orEmpty()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.equals(title.trim(), ignoreCase = true) }
        .distinct()

    fun toSManga(imageUrl: String, fullDetails: Boolean = false): SManga {
        val teams = if (fullDetails) teamNames() else emptyList()
        val manga = SManga(
            url = "/comic/story/$slug",
            title = title,
            altTitles = if (fullDetails) altTitles() else emptyList(),
            thumbnailUrl = coverPath?.let { imageUrlFor(it, imageUrl) },
            banner = if (fullDetails) creditBannerPath?.takeUnless { it.isBlank() }?.let { imageUrlFor(it, imageUrl) } else null,
            artist = if (fullDetails) artist?.takeUnless { it.isBlank() } else null,
            author = if (fullDetails) author?.takeUnless { it.isBlank() } else null,
            status = if (fullDetails) parseStatus(status) else SManga.Status.UNKNOWN,
            description = if (fullDetails) description?.let { htmlToText(it).escapeMarkdown() } else null,
            genres = if (fullDetails) genres?.map { it.name }.orEmpty() else emptyList(),
            originalLanguage = if (fullDetails) this.genres?.firstNotNullOfOrNull { comicTypeLanguage(it.name) } else null,
            contentRating = if (fullDetails && is18Plus) SManga.ContentRating.Adults else null,
            extraInfo = teams.takeIf { it.isNotEmpty() }
                ?.let { listOf(SManga.ExtraInfo("Translation team", it)) }
                .orEmpty(),
            stats = if (fullDetails) SManga.Stats(views = viewsCount, followers = followersCount) else SManga.Stats(),
        )
        if (fullDetails) {
            manga.memo = buildJsonObject {
                this@Story.genres?.firstOrNull()?.slug?.let { put("genreSlug", it) }
                teams.takeIf { it.isNotEmpty() }?.let { put("team", it.joinToString()) }
            }
        }
        return manga
    }
}

@Serializable
class Team(
    val name: String?,
)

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
    fun toSChapters(scanlators: List<String>): List<SChapter> = chapters.map { it.toSChapter(story.slug, scanlators) }
}

@Serializable
class StoryInfo(
    val slug: String,
)

@Serializable
class Chapter(
    val number: Double,
    val title: String?,
    val slug: String,
    @SerialName("published_at") val publishedAt: String?,
) {
    fun toSChapter(storySlug: String, scanlators: List<String>): SChapter {
        val chapterName = title?.takeUnless { it.isBlank() }
            ?: number.toString().removeSuffix(".0")
        return SChapter(
            url = "/comic/story/$storySlug/$slug",
            name = chapterName,
            number = number,
            scanlators = scanlators,
            dateUpload = Instant.tryParse(publishedAt),
        )
    }
}

@Serializable
class ChapterDetail(
    val content: List<String>?,
    @SerialName("content_locked") val contentLocked: Boolean = false,
    @SerialName("content_gating_message") val contentGatingMessage: String?,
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
