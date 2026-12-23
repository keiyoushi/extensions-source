package eu.kanade.tachiyomi.extension.en.iromanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class BrowseDto(
    val items: List<SeriesDto>,
    val hasNext: Boolean,
)

@Serializable
class SeriesDto(
    private val slug: String,
    private val title: String,
    private val cover: String?,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = slug,
        title = title,
        thumbnailUrl = cover?.toCoverUrl(baseUrl),
    )
}

@Serializable
class RelatedDto(val related: List<SeriesDto>)

@Serializable
class DetailsDto(
    private val slug: String,
    private val title: String,
    private val altTitle: String?,
    private val cover: String?,
    private val banner: String?,
    private val authors: List<String>,
    private val artists: List<String>,
    private val type: String,
    private val status: String,
    private val score: Double?,
    private val ratingCount: Int,
    private val views: Long,
    private val memberCount: Long,
    private val year: Int?,
    private val serialization: String?,
    private val colorPct: Int,
    private val synopsis: String?,
    private val genres: List<String>,
    private val tags: List<String>,
    private val chapterList: List<ChapterDto>,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = slug,
        title = title,
        altTitles = altTitle?.split(";").orEmpty(),
        thumbnailUrl = cover?.toCoverUrl(baseUrl),
        banner = banner?.ifEmpty { null }?.let { baseUrl + it },
        author = authors.joinToString(),
        artist = artists.joinToString(),
        status = when (status) {
            "Ongoing" -> SManga.Status.ONGOING
            "Completed" -> SManga.Status.COMPLETED
            "Hiatus" -> SManga.Status.ON_HIATUS
            "Cancelled" -> SManga.Status.CANCELLED
            "Announced" -> SManga.Status.UPCOMING
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = when (type) {
            "Manga" -> "ja"
            "Manhwa" -> "ko"
            "Manhua" -> "zh"
            else -> null
        },
        rating = SManga.Rating.of(score, max = 10, votes = ratingCount),
        stats = SManga.Stats(views = views, followers = memberCount),
        description = MarkdownDescription.Builder().description(synopsis).build(),
        genres = listOf(type) + genres + tags,
        extraInfo = listOf(
            SManga.ExtraInfo("Released", year?.toString()),
            SManga.ExtraInfo("Serialization", serialization),
            SManga.ExtraInfo("Colorized", "$colorPct%"),
        ),
    )

    fun toSChapters() = chapterList.map { it.toSChapter(slug) }.asReversed()
}

@Serializable
class ChapterDto(
    private val number: Double,
    private val title: String?,
    private val publishedAt: String,
    private val colorStatus: String,
) {
    fun toSChapter(slug: String): SChapter {
        val numberText = number.toString().removeSuffix(".0")
        return SChapter(
            url = "$slug/chapter/$numberText",
            name = listOfNotNull("Chapter $numberText", title).joinToString(": "),
            number = number,
            scanlators = listOf(if (colorStatus == "bw") "B&W" else "Colored"),
            dateUpload = Instant.tryParse(publishedAt),
        )
    }
}

@Serializable
class ReaderDto(val pages: List<PageDto>)

@Serializable
class PageDto(val src: String)

@Serializable
class GenreDto(
    val name: String,
    val slug: String,
)

// The largest cover of the site's srcset; the original can be several megabytes
private fun String.toCoverUrl(baseUrl: String) = baseUrl + removeSuffix(".webp") + "-600.webp"
