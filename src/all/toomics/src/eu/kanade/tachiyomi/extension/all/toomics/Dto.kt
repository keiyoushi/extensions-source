package eu.kanade.tachiyomi.extension.all.toomics

import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class SearchDto(
    val searchResult: SearchResult,
)

@Serializable
class SearchResult(
    val hits: Hits,
)

@Serializable
class Hits(
    val total: Total,
    val hits: List<Hit>,
)

@Serializable
class Total(
    val value: Int,
)

@Serializable
class Hit(
    @SerialName("_source") private val series: Series,
) {
    fun toSManga(siteLang: String) = SManga(
        url = seriesUrl(siteLang, series.id),
        title = series.title,
        thumbnailUrl = series.image.cover,
    )
}

@Serializable
class Series(
    @SerialName("toon_idx") val id: Int,
    val title: String,
    val image: Image,
)

@Serializable
class Image(
    @SerialName("adult_thumbnail") private val adult: String?,
    @SerialName("general_thumbnail") private val general: String?,
) {
    // Some adult covers are videos
    val cover get() = listOfNotNull(adult, general).firstOrNull { !it.endsWith(".webm") }
}
