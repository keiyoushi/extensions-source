package eu.kanade.tachiyomi.extension.th.toonjai

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import kotlin.time.Instant

@Serializable
class ItemsDto(val items: List<ContentDto>)

@Serializable
class ContentDto(
    private val name: String,
    private val slug: String,
    private val description: String?,
    private val countryOrigin: String?,
    private val ageRating: String?,
    private val thumbnailImage: String?,
    private val coverImage: String?,
    private val viewTotal: Long?,
    private val likeTotal: Long?,
    private val bookmarkTotal: Long?,
    private val ratingValue: Double = 0.0,
    private val ratingTotal: Int = 0,
    private val completionStatus: String?,
    private val genres: List<GenreDto> = emptyList(),
    private val episodes: List<EpisodeDto> = emptyList(),
) {
    fun toSManga() = SManga(
        url = "/content/$slug",
        title = name,
        thumbnailUrl = thumbnailImage,
        banner = coverImage,
        status = when (completionStatus) {
            "ONGOING" -> SManga.Status.ONGOING
            "COMPLETED" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = when (countryOrigin) {
            "jp" -> "ja"
            "kr" -> "ko"
            "cn" -> "zh"
            else -> countryOrigin
        },
        contentRating = when (ageRating) {
            "G", "PG" -> SManga.ContentRating.Everyone
            "R" -> SManga.ContentRating.Mature
            "NC" -> SManga.ContentRating.Adults
            else -> null
        },
        rating = SManga.Rating.of(if (ratingTotal > 0) ratingValue / ratingTotal else null, max = 5, votes = ratingTotal),
        description = MarkdownDescription.Builder()
            .description(description?.let { Jsoup.parseBodyFragment(it).body() })
            .build(),
        genres = genres.map { it.label },
        stats = SManga.Stats(views = viewTotal, likes = likeTotal, followers = bookmarkTotal),
    )

    fun toSChapters() = episodes.sortedByDescending { it.no }.map { it.toSChapter(slug) }
}

@Serializable
class GenreDto(private val name: String) {
    // Names are "English - ไทย", the site shows the Thai part
    val label get() = name.substringAfter(" - ")
}

@Serializable
class EpisodeDto(
    val no: Double,
    private val name: String?,
    private val publishedAt: String?,
) {
    fun toSChapter(slug: String): SChapter {
        val number = no.toString().removeSuffix(".0")
        val label = "ตอนที่ $number"
        return SChapter(
            url = "/content/$slug/episode/$number",
            name = listOfNotNull(label, name?.takeIf { it.isNotBlank() && it != label }).joinToString(" "),
            number = no,
            dateUpload = Instant.tryParse(publishedAt),
        )
    }
}

@Serializable
class ReaderDto(
    val images: List<String>,
    val isRestricted: Boolean,
    private val slug: String,
    private val episodeNo: JsonPrimitive,
) {
    fun toActionBody(): RequestBody = buildJsonArray {
        add(slug)
        add(episodeNo)
    }.toString().toRequestBody("text/plain;charset=UTF-8".toMediaType())
}

/** The answer of a server action. */
@Serializable
class ImagesDto(
    @SerialName("a") val images: List<String>,
)

@Serializable
class NavLinkDto(private val href: String)
