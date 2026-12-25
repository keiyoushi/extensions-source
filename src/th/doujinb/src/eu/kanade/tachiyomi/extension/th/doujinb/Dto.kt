package eu.kanade.tachiyomi.extension.th.doujinb

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class DetailResponse(
    val data: MangaDto,
)

@Serializable
class MangaDto(
    private val id: Int,
    private val title: String,
    @SerialName("cover_url")
    private val coverUrl: String?,
    private val story: String?,
    private val tags: List<TagDto> = emptyList(),
    private val chapters: List<ChapterDto> = emptyList(),
) {
    // The permitted section and the excluded tags are the only things that decide a series is in: it must be a
    // manhwa and carry none of the excluded tags.
    fun isAllowed(): Boolean = tags.any { it.type == CATEGORY && it.name == MANHWA } &&
        tags.none { it.name in EXCLUDED_TAGS }

    fun toSManga() = SManga(
        url = id.toString(),
        title = title.trim(),
        thumbnailUrl = coverUrl,
        genres = tags.filter { it.type == GENRE && it.name !in STATUS_TAGS }.map { it.name },
        status = seriesStatus(),
        description = MarkdownDescription.Builder()
            .description(story)
            .build(),
        contentRating = SManga.ContentRating.Adults,
        readingMode = SManga.ReadingMode.LongStrip,
    )

    // The status field is "ongoing" for every series, even finished ones, so the tag decides instead.
    private fun seriesStatus(): SManga.Status = when {
        tags.any { it.name == COMPLETED } -> SManga.Status.COMPLETED
        tags.any { it.name == ONGOING } -> SManga.Status.ONGOING
        else -> SManga.Status.UNKNOWN
    }

    // Chapters come oldest first, so reverse them. url is the chapter id for the pages api; memo keeps the series
    // id and rank for the web url. The rank mismatches the title, so the number is left for the app to read.
    fun toChapters(): List<SChapter> = chapters.asReversed().map { ch ->
        SChapter(
            url = ch.chapterId.toString(),
            name = ch.title,
            dateUpload = DATE_FORMAT.tryParseDateTime(ch.createdAt, BANGKOK),
            memo = buildJsonObject {
                put("id", id)
                put("rank", ch.number.substringBefore("."))
            },
        )
    }
}

@Serializable
class TagDto(
    val type: String,
    val name: String,
)

@Serializable
class ChapterDto(
    @SerialName("id")
    val chapterId: Long,
    val number: String,
    val title: String,
    @SerialName("created_at")
    val createdAt: String?,
)

@Serializable
class PagesResponse(
    val data: List<PageDto> = emptyList(),
)

@Serializable
class PageDto(
    val url: String,
)

private const val CATEGORY = "category"
private const val GENRE = "genre"
private const val MANHWA = "มังฮวา"
private const val ONGOING = "ยังไม่จบ"
private const val COMPLETED = "จบแล้ว"
private val STATUS_TAGS = setOf(ONGOING, COMPLETED)
private val EXCLUDED_TAGS = setOf("โล", "โซ", "โลลิ", "โชตะ", "โซตะ", "นักเรียน")
private val BANGKOK = ZoneId.of("Asia/Bangkok")
private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
