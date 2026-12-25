package eu.kanade.tachiyomi.extension.ko.anytoon

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class ResponseDto<T>(
    @SerialName("cdMsg") val code: Int,
    @SerialName("msgContent") val message: String?,
    val data: T?,
)

@Serializable
class TokenDto(val accessToken: String)

@Serializable
class AccountDto(val adult: Boolean)

@Serializable
class MangaListDto(
    val items: List<MangaDto>,
    val hasNext: Boolean,
)

@Serializable
class SearchDto(
    val items: List<MangaDto>,
    private val currentPage: Int,
    private val totalPage: Int,
) {
    val hasNext get() = currentPage < totalPage
}

@Serializable
class MangaDto(
    @JsonNames("contentId") private val webtoonId: Int,
    private val title: String,
    private val thumbnailUrl: String,
    /** An adult series listed without its cover, which the current visitor can't open. */
    @SerialName("adultTeaser") val isAdultTeaser: Boolean = false,
) {
    fun toSManga() = SManga(
        url = webtoonId.toString(),
        title = title.trim(),
        thumbnailUrl = thumbnailUrl,
    )
}

@Serializable
class SeriesDto(
    @SerialName("webtoonId") val id: Int,
    val title: String,
    private val author: String,
    private val coverImageUrl: String,
    private val coverImages: List<String> = emptyList(),
    private val synopsis: String,
    private val genres: List<String>,
    private val keywords: List<String>,
    private val dayOfWeek: Int?,
    val firstEpisodeId: Int,
    private val isAdult: Boolean,
    private val isCompleted: Boolean,
    private val viewCount: Long,
    private val likeCount: Long?,
) {
    fun toSManga() = SManga(
        url = id.toString(),
        title = title.trim(),
        thumbnailUrl = coverImageUrl,
        banner = coverImages.firstOrNull(),
        author = author.split('/', ',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(),
        status = if (isCompleted) SManga.Status.COMPLETED else SManga.Status.ONGOING,
        contentRating = if (isAdult) SManga.ContentRating.Adults else null,
        description = MarkdownDescription.Builder().description(synopsis).build(),
        genres = (genres + keywords).distinct(),
        extraInfo = listOf(SManga.ExtraInfo("연재", releaseDay)),
        stats = SManga.Stats(views = viewCount, likes = likeCount),
        readingMode = SManga.ReadingMode.LongStrip,
    )

    private val releaseDay get() = dayOfWeek
        ?.takeUnless { isCompleted }
        ?.let { "일월화수목금토".getOrNull(it - 1) }
        ?.let { "${it}요일" }
}

@Serializable
class EpisodeDto(
    @SerialName("episodeId") private val id: Int,
    @SerialName("episodeLabel") private val label: String,
    private val title: String,
    private val thumbnailUrl: String?,
    private val regDate: String,
    @SerialName("hit") private val views: Long,
    private val isFree: Boolean,
    private val owned: Boolean = false,
    private val viewPassReadable: Boolean = false,
    private val waitFreeUsed: Boolean = false,
) {
    fun toSChapter(series: SeriesDto, isMember: Boolean): SChapter {
        // The first episode, when it is free, needs no account, unlike the other free ones
        val isSample = isFree && id == series.firstEpisodeId
        // Bought, covered by the unlimited pass, or opened with a free ticket
        val isUnlocked = owned || viewPassReadable || waitFreeUsed
        // Side stories have a label without a number and count on their own in their title
        val number = label.removeSuffix("화").toIntOrNull()
        val subtitle = title.trim()
        return SChapter(
            url = id.toString(),
            name = when {
                subtitle.isEmpty() || subtitle == series.title.trim() -> label
                number == null || number.toString() in subtitle -> subtitle
                else -> "$label $subtitle"
            },
            number = number?.toDouble(),
            dateUpload = DATE_FORMAT.tryParseDate(regDate, ZoneId.of("Asia/Seoul")),
            thumbnail = thumbnailUrl?.let { SChapter.Thumbnail(it, 1.5) },
            contentAccess = when {
                isUnlocked -> SChapter.ContentAccess.Unlocked
                isSample || (isFree && isMember) -> SChapter.ContentAccess.Open
                else -> SChapter.ContentAccess.Locked
            },
            stats = SChapter.Stats(views = views),
            memo = buildJsonObject {
                put("series", series.id)
                put("isSample", isSample)
                put("isReadable", isFree || isUnlocked)
            },
        )
    }
}

@Serializable
class ViewerDto(val htmlBody: String?)

private val DATE_FORMAT = DateTimeFormatter.ofPattern("yy.MM.dd", Locale.ROOT)
