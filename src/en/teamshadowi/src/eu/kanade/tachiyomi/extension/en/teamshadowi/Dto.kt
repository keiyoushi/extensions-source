package eu.kanade.tachiyomi.extension.en.teamshadowi

import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class SeriesResponse(
    val data: List<Series>,
    val hasMore: Boolean,
)

@Serializable
class SearchResponse(
    val series: List<Series>,
)

@Serializable
class Series(
    private val title: String,
    private val slug: String,
    @SerialName("thumbnail_url") private val thumbnailUrl: String?,
    private val status: String?,
    private val description: String?,
    private val genres: List<String>?,
) {
    fun toSManga() = SManga(
        url = "/series/$slug",
        title = title,
        thumbnailUrl = thumbnailUrl,
        status = status.toStatus(),
        description = MarkdownDescription.Builder().description(description).build(),
        genres = genres.orEmpty(),
    )
}

internal fun String?.toStatus(): SManga.Status = when (this?.lowercase()) {
    "ongoing" -> SManga.Status.ONGOING
    "completed" -> SManga.Status.COMPLETED
    "hiatus" -> SManga.Status.ON_HIATUS
    else -> SManga.Status.UNKNOWN
}

@Serializable
class PublicDataSeries(
    val series: SeriesDetails,
    val chapters: List<ChapterData>,
)

@Serializable
class SeriesDetails(
    val title: String,
    val description: String?,
    @SerialName("thumbnail_url") val thumbnailUrl: String?,
    val status: String?,
    val genres: List<String>?,
    val tags: List<String>?,
)

@Serializable
class ChapterData(
    val number: Double,
    val title: String?,
    @SerialName("created_at") val createdAt: String?,
)

@Serializable
class PublicDataChapter(
    val pages: List<String>,
)
