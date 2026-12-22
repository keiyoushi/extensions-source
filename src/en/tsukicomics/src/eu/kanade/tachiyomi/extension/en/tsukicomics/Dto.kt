package eu.kanade.tachiyomi.extension.en.tsukicomics

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.toJsonString
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

@Serializable
class SeriesListDto(val series: List<SeriesDto>)

@Serializable
class SeriesDetailsDto(val series: SeriesDto)

@Serializable
class SeriesDto(
    private val id: String,
    private val title: String,
    private val alternativeTitles: String?,
    private val staff: String?,
    private val description: String?,
    private val coverImage: String?,
    private val author: String?,
    private val artist: String?,
    private val publisher: String?,
    private val genre: String?,
    private val tags: String?,
    private val type: String?,
    private val status: String?,
    private val updateSchedule: String?,
    private val chapters: List<ChapterDto>,
    private val latestChapter: LatestChapterDto?,
    val monthlyViews: Int?,
) {
    val lastUpdate get() = latestChapter?.publishedAt

    fun matches(query: String) = listOfNotNull(title, alternativeTitles, author, genre).any { it.contains(query, ignoreCase = true) }

    fun toSManga() = SManga(
        url = id,
        title = title.trim(),
        thumbnailUrl = coverImage,
        author = author?.trim(),
        artist = artist?.trim(),
        status = when (status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        description = MarkdownDescription.Builder()
            .description(description)
            .build(),
        altTitles = alternativeTitles.splitList(),
        extraInfo = listOf(
            SManga.ExtraInfo("Publisher", publisher),
            SManga.ExtraInfo("Staff", staff),
            SManga.ExtraInfo("Updates", updateSchedule),
        ),
        originalLanguage = when (type?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        },
        genres = listOfNotNull(type?.replaceFirstChar { it.uppercase() }) + genre.splitList() + tags.splitList(),
    )

    private fun String?.splitList() = orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }

    fun toChapters(isSubscriber: Boolean) = chapters.map { it.toSChapter(id, isSubscriber) }.reversed()
}

@Serializable
class LatestChapterDto(val publishedAt: String?)

@Serializable
class ChapterDto(
    private val id: String,
    private val title: String?,
    private val chapterNumber: Float,
    private val publishedAt: String?,
) {
    fun toSChapter(seriesId: String, isSubscriber: Boolean): SChapter {
        val isLocked = !isSubscriber && chapterNumber > LAST_FREE_CHAPTER
        return SChapter(
            url = id,
            name = buildString {
                if (isLocked) append("🔒 ")
                append("Chapter ", chapterNumber.toString().removeSuffix(".0"))
                if (!title.isNullOrBlank()) append(": ", title.trim())
            },
            chapterNumber = chapterNumber,
            dateUpload = Instant.tryParse(publishedAt),
            memo = buildJsonObject {
                put(TsukiComics.MEMO_SERIES, seriesId)
                put(TsukiComics.MEMO_LOCKED, isLocked)
            },
        )
    }

    companion object {
        // The same limit for every series, written in the site's own script
        private const val LAST_FREE_CHAPTER = 3
    }
}

@Serializable
class SubscriptionDto(private val subscription: Subscription?) {
    val isActive get() = subscription?.status == "active"

    @Serializable
    class Subscription(val status: String)
}

@Serializable
class ReaderDto(private val chapter: Chapter) {
    // A page can be 30,000 px tall, so each of its strips is a page in the app
    fun toPages(seriesId: String, chapterId: String): List<Page> = chapter.pages
        .flatMap { page -> page.reader.strips.map { page.reader to it } }
        .mapIndexed { index, (layout, strip) ->
            val tiles = Tiles(seriesId, chapterId, index, layout.width, strip.height, layout.tile, layout.pad, layout.cols, strip.perm)
            Page(index, imageUrl = strip.url.toHttpUrl().newBuilder().fragment(tiles.toJsonString()).build().toString())
        }

    @Serializable
    class Chapter(val pages: List<PageDto>)

    @Serializable
    class PageDto(val reader: Layout)

    @Serializable
    class Layout(val width: Int, val tile: Int, val pad: Int, val cols: Int, val strips: List<Strip>)

    @Serializable
    class Strip(val url: String, val height: Int, val perm: List<Int>)
}

@Serializable
class Tiles(
    val seriesId: String,
    val chapterId: String,
    val index: Int,
    val width: Int,
    val height: Int,
    val size: Int,
    val padding: Int,
    val columns: Int,
    val order: List<Int>,
)
