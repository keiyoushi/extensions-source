package eu.kanade.tachiyomi.extension.zh.renta

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jsoup.Jsoup
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class SearchRequest(
    private val page: Int,
    private val sort: List<Map<String, String>>,
    @SerialName("price_status") private val prices: List<String>,
    @SerialName("query_string") private val query: String = "",
    @SerialName("instalment_status") private val statuses: List<String> = emptyList(),
    @SerialName("category_name") private val categories: List<String> = emptyList(),
    @SerialName("brand_name") private val publisher: String = "",
    private val tags: List<String> = emptyList(),
    private val name: String = "",
    @EncodeDefault private val adult: List<Int> = AGES,
    @EncodeDefault @SerialName("category_group") private val group: String = COMICS,
    @EncodeDefault private val fields: List<String> = listOf("sid", "tid", "name", "author", "instalment_status", "is_adult"),
)

@Serializable
class FilterRequest(
    private val aggregations: List<String>,
    @EncodeDefault @SerialName("aggregation_brand_name_size") private val publisherCount: Int = 2000,
    @EncodeDefault @SerialName("aggregation_tags_size") private val tagCount: Int = 2000,
    @EncodeDefault private val adult: List<Int> = AGES,
    @EncodeDefault @SerialName("category_group") private val group: String = COMICS,
)

@Serializable
class SearchResponse(
    @SerialName("total_hits") private val totalHits: Int,
    private val from: Int,
    val records: List<SearchRecord>,
) {
    val hasNextPage get() = from + records.size < totalHits
}

@Serializable
class SearchRecord(
    private val sid: String,
    private val tid: String,
    private val name: String,
    private val author: List<String>,
    @SerialName("instalment_status") private val status: String?,
    @SerialName("is_adult") private val isAdult: String,
) {
    fun toSManga(coverUrl: String) = SManga(
        url = sid,
        title = name,
        thumbnailUrl = "$coverUrl/$tid.jpg",
        author = author.joinToString().ifEmpty { null },
        status = parseStatus(status),
        contentRating = parseContentRating(isAdult),
    )
}

@Serializable
class FilterResponse(
    val aggregations: List<Aggregation>,
)

@Serializable
class Aggregation(
    val field: String,
    private val buckets: List<Bucket>,
) {
    val options get() = buckets.map { it.key }
}

@Serializable
class Bucket(
    val key: String,
)

@Serializable
class SeriesInfo(
    private val sid: String,
    private val name: String,
    @SerialName("name_alias") private val nameAlias: String?,
    private val author: List<String>,
    @SerialName("brand_name") private val publisher: String?,
    @SerialName("category_name") private val category: String,
    private val tags: List<String>,
    @SerialName("instalment_status") private val status: String?,
    @SerialName("is_adult") private val isAdult: String,
    @SerialName("type_id") private val typeId: Int,
    private val star: Double?,
    @SerialName("comment_count") private val reviewCount: String,
    @SerialName("next_update_date") private val nextUpdate: String?,
) {
    fun toSManga(thumbnailUrl: String, synopsis: String?) = SManga(
        url = sid,
        title = name,
        altTitles = listOfNotNull(nameAlias),
        thumbnailUrl = thumbnailUrl,
        author = author.joinToString().ifEmpty { null },
        status = parseStatus(status),
        originalLanguage = "ko".takeIf { "韓漫" in tags },
        contentRating = parseContentRating(isAdult),
        rating = reviewCount.toInt().takeIf { it > 0 }?.let { SManga.Rating.of(star, 5, it) },
        description = MarkdownDescription.Builder()
            .description(synopsis?.let { Jsoup.parseBodyFragment(it).body() })
            .build(),
        genres = listOf(category) + tags,
        extraInfo = listOf(SManga.ExtraInfo("出版社", publisher), SManga.ExtraInfo("下次更新日", nextUpdate)),
        readingMode = if (typeId == VERTICAL_TYPE) SManga.ReadingMode.LongStrip else null,
    )
}

@Serializable
class VolumeList(
    @SerialName("itemTitles") val volumes: List<Volume>,
)

@Serializable
class Volume(
    val id: String,
    private val name: String,
    @SerialName("vol_label") private val label: String?,
    @SerialName("vol_no") private val position: String,
    val detail: String?,
    private val start: String?,
    private val sample: String,
    private val status: String,
    @SerialName("provide_free_reading") private val isFree: Boolean,
    @SerialName("is_free") private val isCampaignFree: Boolean,
) {
    val isDiscontinued get() = status == "1"

    /** The chapter, with what its reader opens as: the free or bought volume, or its sample. */
    fun toSChapter(coverUrl: String, isOwned: Boolean): SChapter {
        val access = when {
            isFree || isCampaignFree -> Access.FREE
            isOwned -> Access.OWNED
            sample == "1" -> Access.SAMPLE
            else -> Access.NONE
        }
        val volume = label?.let(VOLUME_REGEX::find)?.groupValues?.get(1)?.toInt()
        val episode = label?.let(EPISODE_REGEX::find)
        return SChapter(
            url = id,
            name = label ?: name,
            volume = volume,
            number = when {
                volume != null -> volume.toDouble()
                episode == null -> null
                // Later seasons ("S2 第1話") count from 1 again
                episode.range.first > 0 -> position.toDouble()
                else -> episode.groupValues[1].toDouble()
            },
            thumbnail = SChapter.Thumbnail("$coverUrl/$id.jpg", 0.7),
            dateUpload = dateFormat.tryParseDate(start, siteZone),
            contentAccess = when (access) {
                Access.FREE -> SChapter.ContentAccess.Open
                Access.OWNED -> SChapter.ContentAccess.Unlocked
                else -> SChapter.ContentAccess.Locked
            },
            note = "試閱".takeIf { access == Access.SAMPLE },
            memo = buildJsonObject { put("access", access.name) },
        )
    }
}

enum class Access { FREE, OWNED, SAMPLE, NONE }

@Serializable
class PriceResult(
    private val data: List<VolumePrice>,
) {
    val ownedIds get() = data.filter { it.isOwned }.map { it.id }.toSet()
}

@Serializable
class VolumePrice(
    @SerialName("title_id") private val titleId: Int,
    private val rentalInfo: RentalInfo,
) {
    val id get() = titleId.toString()

    // 1 is rented, 2 a rental that ran out, 3 bought
    val isOwned get() = rentalInfo.status == 1 || rentalInfo.status == 3
}

@Serializable
class RentalInfo(
    val status: Int,
)

@Serializable
class ItemList(
    val items: List<ListedItem>,
)

@Serializable
class ListedItem(
    private val sid: Int,
    private val tid: Int,
    private val name: String,
    private val author: String?,
    // Only set in the weekly rankings
    val rank: Int?,
) {
    fun toSManga(coverUrl: String) = SManga(
        url = sid.toString(),
        title = name,
        thumbnailUrl = "$coverUrl/$tid.jpg",
        author = author,
    )
}

@Serializable
class AccessToken(
    val accessToken: String?,
)

@Serializable
class Manifest(
    val pages: List<ManifestPage>,
)

@Serializable
class ManifestPage(
    val src: String,
)

val STATUSES = mapOf(
    "連載中" to SManga.Status.ONGOING,
    "已完結" to SManga.Status.COMPLETED,
)

val AGES = listOf(0, 1)

private const val COMICS = "漫畫"

// "第7冊 完", "Vol.1(上)"
private val VOLUME_REGEX = Regex("""^(?:第(?=\d+冊)|vol\.)(\d+)""", RegexOption.IGNORE_CASE)

// "第18.5話", "第27話（前篇）"
private val EPISODE_REGEX = Regex("""第(\d+(?:\.\d+)?)話""")

private fun parseStatus(status: String?) = STATUSES[status] ?: SManga.Status.UNKNOWN

private fun parseContentRating(isAdult: String) = SManga.ContentRating.Adults.takeIf { isAdult == "1" }

private const val VERTICAL_TYPE = 5

private val siteZone = ZoneId.of("Asia/Taipei")
private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)
