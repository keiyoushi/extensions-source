package eu.kanade.tachiyomi.extension.fr.toonkr

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup

@Serializable
class BrowseDto(
    val items: List<SeriesDto> = emptyList(),
    val total: Int = 0,
)

@Serializable
class SeriesDto(
    private val slug: String,
    private val title: String,
    private val cover: String,
    private val status: String,
    private val synopsis: String?,
    private val altTitles: String?,
    private val views: Long?,
    private val libraryCount: Long = 0,
    private val ratingAvg: Double?,
    private val ratingCount: Int = 0,
    private val sourceRating: Double?,
    private val genres: List<String> = emptyList(),
    private val people: List<PersonDto> = emptyList(),
    private val type: String?,
    private val year: Int?,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = slug,
        title = title,
        thumbnailUrl = baseUrl.toHttpUrl().resolve(cover)?.toString(),
        altTitles = altTitles.toAltTitles(),
        author = people.ofRole("auteur"),
        artist = people.ofRole("artiste"),
        description = synopsis.toDescription(),
        status = status.toStatus(),
        genres = genres,
        contentRating = SManga.ContentRating.Adults,
        rating = SManga.Rating.of(ratingAvg, 5, ratingCount) ?: SManga.Rating.of(sourceRating, 5),
        stats = SManga.Stats(views = views, followers = libraryCount),
        originalLanguage = comicTypeLanguage(type),
        extraInfo = listOf(SManga.ExtraInfo("Année", year?.toString())),
        readingMode = SManga.ReadingMode.LongStrip,
    )
}

@Serializable
class PersonDto(
    val role: String,
    val name: String,
)

@Serializable
class ChapterDto(
    private val id: Long,
    private val number: String?,
    private val title: String?,
) {
    fun toSChapter() = SChapter(
        url = id.toString(),
        name = title ?: "Chapitre ${number.orEmpty()}",
        number = number?.toDoubleOrNull() ?: Double.NaN,
    )
}

@Serializable
class ChapterRefDto(
    val seriesSlug: String,
)

@Serializable
class PageDto(
    val url: String,
)

@Serializable
class CategoriesDto(
    val items: List<CategoryDto> = emptyList(),
)

@Serializable
class CategoryDto(
    val name: String,
    val genre: String,
)

private fun List<PersonDto>.ofRole(role: String) = filter { it.role == role }.joinToString { it.name }.ifBlank { null }

private fun String?.toAltTitles() = this?.split("/")?.map { it.trim() }?.filter { it.isNotEmpty() && it != "Updating" }.orEmpty()

private fun String?.toDescription() = this?.let {
    MarkdownDescription.Builder().description(Jsoup.parseBodyFragment(it).body()).build()
}

private fun String.toStatus() = when (this) {
    "OnGoing" -> SManga.Status.ONGOING
    "Completed" -> SManga.Status.COMPLETED
    else -> SManga.Status.UNKNOWN
}
