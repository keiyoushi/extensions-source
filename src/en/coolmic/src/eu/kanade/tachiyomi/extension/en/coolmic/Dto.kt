package eu.kanade.tachiyomi.extension.en.coolmic

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.collections.flatten
import kotlin.text.padStart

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
    fun toSManga(cdnUrl: String) = SManga.create().apply {
        url = titleId.toString()
        title = titleName
        val id = titleId.toString().padStart(9, '0')
        thumbnailUrl = "$cdnUrl/titles/${id.take(3)}/${id.take(6)}/$id/${id}_large_vertical.jpg"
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
    fun toSManga() = SManga.create().apply {
        title = name
        artist = artists?.joinToString { it.name }
        description = buildString {
            summary?.let { append(it) }
            agency?.let { append("\n\nPublisher: $it") }
            if (isMature == true) append("\n\nRating: 18+")
        }
        genre = listOfNotNull(this@Title.genres, subGenres, tags)
            .flatten()
            .map(NamedEntity::name)
            .distinct()
            .joinToString()
        status = if (isCompleted == true) SManga.Status.COMPLETED else SManga.Status.ONGOING
        thumbnailUrl = this@Title.thumbnailUrl?.replace("_vertical.jpg", "_large_vertical.jpg")
    }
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
    @SerialName("display_order") private val displayOrder: Int?,
) {
    val isLocked: Boolean
        get() = isFree == false && wasPurchased == false

    fun toSChapter() = SChapter.create().apply {
        val lock = if (isLocked) "🔒 " else ""
        url = id.toString()
        name = lock + "Chapter ${this@Episode.number}"
        dateUpload = dateFormat.tryParseDate(startAt)
        chapterNumber = displayOrder?.toFloat() ?: -1f
    }
}

private val dateFormat = DateTimeFormatter.ofPattern("M/d/yy", Locale.ROOT)

@Serializable
class ViewerResponse(
    @SerialName("image_data") val imageData: List<ImageData>?,
)

@Serializable
class ImageData(
    val num: Int,
    val path: String,
)

@Serializable
class PageResponse(
    @SerialName("encrypted_image") val encryptedImage: String,
    val iv: String,
    val salt: String,
    val iterations: Int,
    @SerialName("kms_encrypted_data_key") val kmsEncryptedDataKey: String,
    @SerialName("file_name") val fileName: String,
)

@Suppress("unused")
@Serializable
class KeyRequestBody(
    @SerialName("encrypted_key") val encryptedKey: String,
    @SerialName("file_name") val fileName: String,
)

@Serializable
class KeyResponse(
    @SerialName("decrypted_key") val decryptedKey: String,
)
