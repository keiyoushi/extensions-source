package eu.kanade.tachiyomi.extension.all.namicomi.dto

import keiyoushi.source.model.SManga
import keiyoushi.utils.long
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

typealias StatsDto = ResponseDto<StatsDataDto>

typealias RatingDto = ResponseDto<RatingDataDto>

@Serializable
@SerialName("composite_stats")
class StatsDataDto(override val attributes: StatsAttributesDto?) : EntityDto()

@Serializable
class StatsAttributesDto(
    private val viewCount: Long,
    private val followCount: Long,
    private val extra: StatsExtraDto,
) : AttributesDto {
    // The same sums the site shows
    fun toStats() = SManga.Stats(
        views = viewCount + extra.totalChapterViews.sumOfLanguages(),
        likes = extra.totalChapterReactions.sumOfLanguages(),
        followers = followCount,
    )
}

@Serializable
class StatsExtraDto(
    val totalChapterViews: JsonElement,
    val totalChapterReactions: JsonElement,
)

// An empty array rather than an object for a title without chapters
private fun JsonElement.sumOfLanguages(): Long = (this as? JsonObject)?.values.orEmpty().sumOf { it.long }

@Serializable
@SerialName("title_rating")
class RatingDataDto(override val attributes: RatingAttributesDto?) : EntityDto()

@Serializable
class RatingAttributesDto(
    private val rating: Double,
    private val count: Int,
) : AttributesDto {
    fun toRating() = if (count > 0) SManga.Rating.of(rating, 5, count) else null
}
