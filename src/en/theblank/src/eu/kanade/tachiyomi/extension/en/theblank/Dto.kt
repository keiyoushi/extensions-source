package eu.kanade.tachiyomi.extension.en.theblank

import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class ListResponse<T>(
    val data: List<T>,
    @SerialName("next_cursor") val nextCursor: String?,
)

@Serializable
class DataResponse<T>(val data: T)

@Serializable
class MeDto(val account: Account) {
    @Serializable
    class Account(
        val required: Boolean,
        @SerialName("signed_in") val signedIn: Boolean,
    )
}

@Serializable
class SeriesDto(
    val uid: String,
    val title: String,
    @SerialName("alternative_titles") val alternativeTitles: List<String>,
    private val synopsis: String?,
    val cover: Cover?,
    private val authors: List<String>,
    private val artists: List<String>,
    val genres: List<String>,
    val type: String?,
    val status: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("last_chapter_at") val lastChapterAt: String?,
) {
    @Serializable
    class Cover(val url: String, val version: String)

    fun toSManga() = SManga.create().apply {
        url = uid
        title = this@SeriesDto.title
        thumbnail_url = cover?.let { "http://$LOOPBACK_HOST/series/$uid/cover?v=${it.version}" }
        author = authors.joinToString().ifEmpty { null }
        artist = artists.joinToString().ifEmpty { null }
        genre = (listOfNotNull(type) + this@SeriesDto.genres).joinToString()
        status = when (this@SeriesDto.status) {
            "ongoing", "upcoming" -> SManga.ONGOING
            "finished" -> SManga.COMPLETED
            "dropped" -> SManga.CANCELLED
            "onhold" -> SManga.ON_HIATUS
            else -> SManga.UNKNOWN
        }
        description = MarkdownDescription.Builder()
            .description(synopsis)
            .altTitles(alternativeTitles)
            .build()
    }
}

@Serializable
class ChapterDto(
    private val uid: String,
    val number: Float,
    @SerialName("display_number") val displayNumber: Float,
    private val title: String,
    @SerialName("published_at") private val publishedAt: String,
) {
    fun toSChapter(chapterNumber: Float) = SChapter.create().apply {
        url = uid
        name = title
        chapter_number = chapterNumber
        date_upload = Instant.tryParse(publishedAt)
    }
}

// number is the site's order but drifts as a value; displayNumber is what readers see but can repeat or go back
// (specials, mislabels), so a chapter that doesn't rise gets a number just after the previous one
fun List<ChapterDto>.toSChapters(): List<SChapter> {
    var last = Float.NEGATIVE_INFINITY
    return sortedBy { it.number }
        .map { chapter ->
            last = if (chapter.displayNumber > last) chapter.displayNumber else last + 0.01f
            chapter.toSChapter(last)
        }
        .reversed()
}

@Serializable
class ChapterPagesDto(
    val uid: String,
    @SerialName("pages_version") private val pagesVersion: String,
    private val pages: List<PageDto>,
) {
    @Serializable
    class PageDto(val url: String)

    val pageUrls get() = pages.map { it.url }

    fun toPages() = pages.indices.map { index ->
        Page(index, imageUrl = "http://$LOOPBACK_HOST/chapters/$uid/pages/$index?v=$pagesVersion")
    }
}
