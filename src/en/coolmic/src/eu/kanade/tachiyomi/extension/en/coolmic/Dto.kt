package eu.kanade.tachiyomi.extension.en.coolmic

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class SeriesResponse(
    val total: Int,
    val results: List<Result>,
)

@Serializable
class Result(
    @SerialName("title_id") private val titleId: Int,
    @SerialName("title_name") private val titleName: String,
) {
    fun toSManga(cdnUrl: String): SManga {
        val id = titleId.toString().padStart(9, '0')
        return SManga(
            url = titleId.toString(),
            title = titleName,
            thumbnailUrl = "$cdnUrl/titles/${id.take(3)}/${id.take(6)}/$id/${id}_large_vertical.jpg",
        )
    }
}

@Serializable
class DetailsResponse(
    val title: Title,
    val episodes: List<Episode>,
)

@Serializable
class Title(
    private val name: String,
    private val summary: String?,
    @SerialName("vertical_thumbnail_url") private val thumbnailUrl: String?,
    private val artists: List<NamedEntity>?,
    private val genres: List<NamedEntity>?,
    @SerialName("sub_genres") private val subGenres: List<NamedEntity>?,
    private val tags: List<NamedEntity>?,
    @SerialName("is_completed") private val isCompleted: Boolean?,
    @SerialName("is_mature") private val isMature: Boolean?,
    private val agency: String?,
) {
    fun toSManga(url: String) = SManga(
        url = url,
        title = name,
        thumbnailUrl = thumbnailUrl?.replace("_vertical.jpg", "_large_vertical.jpg"),
        artist = artists?.joinToString { it.name },
        status = if (isCompleted == true) SManga.Status.COMPLETED else SManga.Status.ONGOING,
        contentRating = if (isMature == true) SManga.ContentRating.Adults else null,
        description = MarkdownDescription.Builder()
            .description(summary)
            .build(),
        extraInfo = listOf(
            SManga.ExtraInfo("Publisher", agency),
            SManga.ExtraInfo("Rating", "18+".takeIf { isMature == true }),
        ),
        genres = listOfNotNull(genres, subGenres, tags)
            .flatten()
            .map(NamedEntity::name)
            .distinct(),
    )
}

@Serializable
class NamedEntity(
    val name: String,
)

@Serializable
class Episode(
    private val id: Int,
    private val number: String,
    @SerialName("start_at") private val startAt: String?,
    @SerialName("is_free") private val isFree: Boolean?,
    @SerialName("was_purchased") private val wasPurchased: Boolean?,
) {
    val isLocked: Boolean
        get() = isFree == false && wasPurchased == false

    fun toSChapter() = SChapter(
        url = id.toString(),
        name = "Chapter $number",
        dateUpload = dateFormat.tryParseDate(startAt, siteZone),
        number = number.toDoubleOrNull() ?: Double.NaN,
        contentAccess = if (isLocked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
    )
}

private val dateFormat = DateTimeFormatter.ofPattern("M/d/yy", Locale.ROOT)
private val siteZone = ZoneId.of("America/Los_Angeles")

@Serializable
class ViewerResponse(
    @SerialName("image_data") val imageData: List<ImageData>?,
)

@Serializable
class ImageData(
    val path: String,
)
