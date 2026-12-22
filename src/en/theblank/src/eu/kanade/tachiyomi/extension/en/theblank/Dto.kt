package eu.kanade.tachiyomi.extension.en.theblank

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.round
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
    val slug: String,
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
        memo = buildJsonObject { put("slug", slug) }
        thumbnailUrl = cover?.let { "http://$LOOPBACK_HOST/series/$uid/cover?v=${it.version}" }
        author = authors.joinToString().ifEmpty { null }
        artist = artists.joinToString().ifEmpty { null }
        genres = (listOfNotNull(type) + this@SeriesDto.genres)
        originalLanguage = comicTypeLanguage(type)
        status = when (this@SeriesDto.status) {
            "ongoing" -> SManga.Status.ONGOING
            "upcoming" -> SManga.Status.UPCOMING
            "finished" -> SManga.Status.COMPLETED
            "dropped" -> SManga.Status.DROPPED
            "onhold" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
        description = MarkdownDescription.Builder()
            .description(synopsis)
            .build()
        altTitles = alternativeTitles
    }
}

@Serializable
class ChapterDto(
    private val uid: String,
    val number: Double,
    @SerialName("display_number") val displayNumber: Double,
    private val title: String,
    @SerialName("published_at") private val publishedAt: String,
    @SerialName("series_teams") private val seriesTeams: List<String>,
) {
    fun toSChapter(chapterNumber: Double, seriesSlug: String?) = SChapter(
        url = uid,
        name = title,
        number = chapterNumber,
        scanlators = seriesTeams,
        memo = buildJsonObject { seriesSlug?.let { put("slug", it) } },
        dateUpload = Instant.tryParse(publishedAt),
    )
}

// number is the site's order but drifts as a value; displayNumber is what readers see but can repeat or go back
// (specials, mislabels), so a chapter that doesn't rise gets a number just after the previous one
fun List<ChapterDto>.toSChapters(seriesSlug: String?): List<SChapter> {
    var last = Double.NEGATIVE_INFINITY
    return sortedBy { it.number }
        .map { chapter ->
            // rounded because 0.01 steps drift as a Double (1.2000000000000002)
            last = if (chapter.displayNumber > last) chapter.displayNumber else round((last + 0.01) * 100) / 100
            chapter.toSChapter(last, seriesSlug)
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
