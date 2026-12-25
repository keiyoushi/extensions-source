package eu.kanade.tachiyomi.extension.ko.goraetoon

import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class SeriesDto(
    @SerialName("public_id")
    val id: String,
    private val title: String,
    private val author: String?,
    @SerialName("cover_path")
    private val cover: String?,
    val status: String?,
    @SerialName("age_rating")
    val ageRating: String?,
    @SerialName("publish_day")
    val publishDay: String?,
    val platform: OptionDto?,
    val genres: List<OptionDto> = emptyList(),
    @SerialName("view_count_total")
    val views: Long = 0,
    @SerialName("latest_episode_id")
    val latestEpisodeId: Long?,
) {
    val genreSlugs get() = genres.map { it.slug }

    fun matches(query: String): Boolean {
        if (query.isBlank()) return true
        val text = query.withoutSpaces()
        return title.withoutSpaces().contains(text, true) ||
            author.orEmpty().withoutSpaces().contains(text, true)
    }

    fun toSManga() = SManga(
        url = id,
        title = title.trim(),
        thumbnailUrl = cover,
        author = author.toAuthor(),
        status = status.toStatus(),
        genres = listOfNotNull(platform?.name) + genres.map { it.name },
        contentRating = ageRating.toContentRating(),
        stats = SManga.Stats(views = views),
        readingMode = SManga.ReadingMode.LongStrip,
    )
}

@Serializable
class OptionDto(
    val name: String,
    val slug: String,
)

@Serializable
class OptionsDto(
    val days: Map<String, String> = emptyMap(),
    val statuses: Map<String, String> = emptyMap(),
    @SerialName("age_ratings")
    val ageRatings: Map<String, String> = emptyMap(),
    val platforms: List<OptionDto> = emptyList(),
    val genres: List<OptionDto> = emptyList(),
)

fun String?.toAuthor() = this?.split(",")
    ?.map(String::trim)
    ?.filter(String::isNotEmpty)
    ?.joinToString()
    ?.ifEmpty { null }

fun String?.toStatus() = when (this) {
    "ongoing" -> SManga.Status.ONGOING
    "completed" -> SManga.Status.COMPLETED
    "paused" -> SManga.Status.ON_HIATUS
    else -> SManga.Status.UNKNOWN
}

fun String?.toContentRating() = when (this) {
    "19" -> SManga.ContentRating.Adults
    "12", "15" -> SManga.ContentRating.Teen
    else -> null
}

private fun String.withoutSpaces() = filterNot { it.isWhitespace() }
