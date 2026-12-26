package eu.kanade.tachiyomi.extension.all.indianmanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Instant

@Serializable
class MangaListResponseDto(
    val items: List<MangaDto> = emptyList(),
    val total: Int = 0,
)

@Serializable
class MangaDto(
    private val slug: String,
    private val title: String,
    private val synopsis: String?,
    @SerialName("cover_image_url") private val coverImageUrl: String?,
    private val genres: List<String> = emptyList(),
    private val genre: String?,
    private val status: String?,
    private val language: String?,
    private val creator: CreatorDto?,
    @SerialName("total_views") private val totalViews: Long?,
    @SerialName("total_likes") private val totalLikes: Long?,
    @SerialName("subscriber_count") private val subscriberCount: Long?,
) {
    fun toSManga(): SManga = SManga(
        url = slug,
        title = title,
        thumbnailUrl = coverImageUrl,
        description = MarkdownDescription.Builder().description(synopsis).build(),
        author = creator?.name?.takeIf(String::isNotBlank) ?: creator?.username,
        genres = genres.ifEmpty { listOfNotNull(genre) },
        status = when (status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled", "canceled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        language = when (language?.lowercase()) {
            "en" -> "en"
            "hi" -> "hi"
            "hinglish" -> "hi-Latn"
            else -> null
        },
        stats = SManga.Stats(
            views = totalViews,
            likes = totalLikes,
            followers = subscriberCount,
        ),
    )
}

@Serializable
class CreatorDto(
    val name: String?,
    val username: String?,
)

@Serializable
class ChapterListResponseDto(
    val items: List<ChapterDto> = emptyList(),
)

@Serializable
class ChapterDto(
    @SerialName("chapter_number") private val chapterNumber: Double,
    private val title: String?,
    @SerialName("is_free") private val isFree: Boolean = true,
    @SerialName("is_premium") private val isPremium: Boolean = false,
    @SerialName("is_hidden") val isHidden: Boolean = false,
    @SerialName("published_at") private val publishedAt: String?,
    @SerialName("early_access_until") private val earlyAccessUntil: String?,
    @SerialName("view_count") private val viewCount: Long?,
    @SerialName("like_count") private val likeCount: Long?,
) {
    fun toSChapter(slug: String): SChapter {
        val formattedNumber = chapterNumber.toString().removeSuffix(".0")
        val chapterName = title?.trim()?.takeIf(String::isNotEmpty) ?: "Chapter $formattedNumber"
        val earlyAccessMs = Instant.tryParse(earlyAccessUntil)
        val earlyAccessAt = earlyAccessMs.takeIf { it > 0L }?.let(Instant::fromEpochMilliseconds)
        val contentAccess = when {
            earlyAccessAt != null && earlyAccessAt > Clock.System.now() -> {
                SChapter.ContentAccess.Scheduled(earlyAccessAt)
            }
            isPremium && !isFree -> SChapter.ContentAccess.Locked
            else -> SChapter.ContentAccess.Open
        }
        return SChapter(
            url = "$slug/$formattedNumber",
            name = chapterName,
            number = chapterNumber,
            dateUpload = Instant.tryParse(publishedAt),
            contentAccess = contentAccess,
            stats = SChapter.Stats(views = viewCount, likes = likeCount),
        )
    }

    val order: Double
        get() = chapterNumber
}

@Serializable
class ChapterPanelsPropsDto(
    val panels: List<ChapterPanelDto> = emptyList(),
)

@Serializable
class ChapterPanelDto(
    @SerialName("panel_order") val panelOrder: Int = 0,
    @SerialName("image_url") val imageUrl: String,
)
