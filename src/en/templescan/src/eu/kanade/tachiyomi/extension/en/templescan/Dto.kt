package eu.kanade.tachiyomi.extension.en.templescan

import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class SeriesDetail(
    val title: String,
    val description: String?,
    val author: String?,
    val studio: String?,
    @SerialName("release_year") val releaseYear: String?,
    @SerialName("alternative_names") val alternativeNames: String?,
    val adult: Boolean = false,
    val status: String?,
    @SerialName("total_views") val totalViews: Long?,
    @SerialName("series_slug") val seriesSlug: String,
    val thumbnail: String?,
    @SerialName("tag_series") val tagSeries: List<SeriesTag> = emptyList(),
    @SerialName("Chapter") val chapters: List<SeriesChapter>,
)

@Serializable
class SeriesTag(val tag: SeriesTagName)

@Serializable
class SeriesTagName(val name: String)

@Serializable
class SeriesChapter(
    @SerialName("chapter_name") val name: String,
    @SerialName("chapter_title") val title: String?,
    @SerialName("chapter_slug") val slug: String,
    val price: Int = 0,
    @SerialName("created_at") val createdAt: String?,
)

@Serializable
class ReaderPage(val token: String)

@Serializable
class ChapterImages(val images: List<String>)

fun parseStatus(status: String?) = when (status?.lowercase()) {
    "ongoing" -> SManga.Status.ONGOING
    "hiatus" -> SManga.Status.ON_HIATUS
    "completed" -> SManga.Status.COMPLETED
    "canceled" -> SManga.Status.CANCELLED
    "dropped" -> SManga.Status.DROPPED
    else -> SManga.Status.UNKNOWN
}
