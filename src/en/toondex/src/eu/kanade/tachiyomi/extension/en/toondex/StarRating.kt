package eu.kanade.tachiyomi.extension.en.toondex

import keiyoushi.source.model.SManga
import kotlinx.serialization.Serializable

@Serializable
class StarRating(
    private val averageRating: Double,
    private val ratingCount: Int,
) {
    fun toRating() = if (ratingCount > 0) SManga.Rating.of(averageRating, 5, ratingCount) else null
}
