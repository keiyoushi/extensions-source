package eu.kanade.tachiyomi.extension.en.yaoihub

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class SeriesDto(
    private val name: String,
    private val alternateName: List<String> = emptyList(),
    private val description: String?,
    private val image: String?,
    private val genre: List<String>,
    private val author: List<PersonDto>,
    private val illustrator: List<PersonDto>,
    private val aggregateRating: RatingDto?,
) {
    fun toSManga(slug: String) = SManga(
        url = slug,
        title = name,
        altTitles = alternateName,
        thumbnailUrl = image,
        artist = illustrator.joinToString { it.name },
        author = author.joinToString { it.name },
        rating = aggregateRating?.let { SManga.Rating.of(it.ratingValue, it.bestRating, it.ratingCount) },
        description = MarkdownDescription.Builder()
            .description(description)
            .build(),
        genres = genre,
    )
}

@Serializable
class PersonDto(
    val name: String,
)

@Serializable
class RatingDto(
    val ratingValue: Double,
    val ratingCount: Int,
    val bestRating: Int,
)

// Props of the chapter list component, present with an empty list when a series has no chapters
@Serializable
class ChapterListDto(
    val mangaSlug: String,
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    private val number: Double,
    private val slug: String,
    private val title: String?,
    private val publishedAt: String,
    private val viewCount: Long,
) {
    fun toSChapter(mangaSlug: String) = SChapter(
        url = "$mangaSlug/$slug",
        name = listOfNotNull("Chapter ${number.toString().removeSuffix(".0")}", title).joinToString(" - "),
        number = number,
        dateUpload = Instant.tryParse(publishedAt),
        stats = SChapter.Stats(views = viewCount),
    )
}

@Serializable
class ReaderChapterDto(
    val images: List<ImageDto>,
)

@Serializable
class ImageDto(
    val url: String,
)
