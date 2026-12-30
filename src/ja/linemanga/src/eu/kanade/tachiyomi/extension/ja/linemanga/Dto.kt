package eu.kanade.tachiyomi.extension.ja.linemanga

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class EntryResponse(
    val result: Result,
)

@Serializable
class Result(
    @JsonNames("rows") private val items: List<Item>,
    private val pager: Pager?,
) {
    fun toMangasPage(): MangasPage {
        val mangas = items.filter { it.isLightNovel != true }.map { it.toSManga() }
        return MangasPage(mangas, pager?.hasNext == true)
    }
}

@Serializable
class Item(
    private val thumbnail: String?,
    @SerialName("is_light_novel") val isLightNovel: Boolean?,
    private val id: String,
    private val name: String,
) {
    fun toSManga(): SManga = SManga.create().apply {
        url = id
        title = name
        thumbnailUrl = thumbnail?.toThumbnail()
    }
}

@Serializable
class Pager(
    val hasNext: Boolean?,
)

@Serializable
class EntryDetails(
    val result: ResultDetails,
)

@Serializable
class ResultDetails(
    val product: Product,
    val rows: List<Rows>,
)

@Serializable
class Product(
    @SerialName("publisher_name") private val publisherName: String?,
    @SerialName("series_name") private val seriesName: String?,
    @SerialName("periodic_description") private val periodicDescription: String?,
    private val authors: List<Author>?,
    @SerialName("is_restricted18") private val isRestricted18: Boolean?,
    private val thumbnail: String?,
    @SerialName("genre_name") private val genreName: String?,
    private val caption: String?,
    private val name: String,
    private val explanation: String?,
    private val conclusion: Boolean?,
) {
    fun toSManga(): SManga = SManga.create().apply {
        title = seriesName ?: name
        thumbnailUrl = thumbnail?.toThumbnail()
        author = authors?.joinToString { it.name }
        description = buildString {
            if (!caption.isNullOrBlank()) {
                append("$caption\n\n")
            }

            append(explanation)

            if (!periodicDescription.isNullOrBlank()) {
                append("\n\n$periodicDescription")
            }
        }
        if (isRestricted18 == true) contentRating = SManga.ContentRating.Adults
        extraInfo = listOf(SManga.ExtraInfo("Publisher", publisherName))
        genres = listOfNotNull(genreName)
        status = when (conclusion) {
            true -> SManga.Status.COMPLETED
            false -> SManga.Status.ONGOING
            null -> SManga.Status.UNKNOWN
        }
    }
}

@Serializable
class Author(
    val name: String,
)

@Serializable
class Rows(
    private val name: String,
    @SerialName("selling_buy_price") private val sellingBuyPrice: Int?,
    private val id: String,
    @SerialName("permit_start") private val permitStart: String?,
    @SerialName("fin_of_purchase") private val finOfPurchase: Int?,
    @SerialName("series_name") private val seriesName: String?,
    private val volume: Int,
    @SerialName("expired_on") private val expiredOn: Long?,
) {
    val isLocked: Boolean
        get() {
            if (sellingBuyPrice == null) return finOfPurchase != 1
            if (expiredOn != null) return false
            return sellingBuyPrice > 0
        }

    fun toSChapter(isBundled: Boolean): SChapter {
        // The site counts from zero, and a periodic title's rows are episodes rather than volumes.
        val position = volume + 1
        return SChapter(
            url = id,
            name = if (seriesName != null) name.replace(seriesName, "").trim() else name,
            volume = position.takeIf { isBundled },
            number = if (isBundled) Double.NaN else position.toDouble(),
            dateUpload = dateFormat.tryParseDate(permitStart, JST),
            contentAccess = if (isLocked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
        )
    }
}

private fun String.toThumbnail(): String = this.toHttpUrl().newBuilder().removePathSegment(1).build().toString()

val JST: ZoneId = ZoneId.of("Asia/Tokyo")
private val dateFormat = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.ROOT)
