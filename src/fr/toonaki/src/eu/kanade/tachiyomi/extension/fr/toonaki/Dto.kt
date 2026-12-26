package eu.kanade.tachiyomi.extension.fr.toonaki

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

const val MEMO_SLUG = "slug"

private val NUMBER_TITLE_REGEX = Regex("""ch(?:apitre)? ?[\d.]+""", RegexOption.IGNORE_CASE)

private fun String.siteName() = toHttpUrl().host.removePrefix("www.")

@Serializable
class SeriesDto(
    private val name: String,
    private val alternateName: List<String>?,
    private val description: String,
    private val image: String,
    private val genre: List<String>,
    private val aggregateRating: RatingDto?,
) {
    fun toSManga(slug: String) = SManga(
        url = slug,
        title = name,
        altTitles = alternateName.orEmpty().map { it.trimEnd(',') },
        thumbnailUrl = image,
        rating = aggregateRating?.let { SManga.Rating.of(it.ratingValue, max = 5, votes = it.ratingCount) },
        description = MarkdownDescription.Builder().description(description).build(),
        genres = genre,
    )
}

@Serializable
class RatingDto(
    val ratingValue: Double,
    val ratingCount: Int,
)

@Serializable
class ChapterListDto(
    private val chapters: List<ChapterDto>,
    private val webtoonStatus: String,
) {
    val status get() = when (webtoonStatus) {
        "ONGOING" -> SManga.Status.ONGOING
        "COMPLETED" -> SManga.Status.COMPLETED
        "HIATUS" -> SManga.Status.ON_HIATUS
        else -> SManga.Status.UNKNOWN
    }

    val officialLinks get() = chapters.mapNotNull { it.officialUrl }
        .distinct()
        .map { SManga.ExternalLink(it.siteName(), it) }

    // The first ten chapters are free, even those marked as premium
    fun toSChapters(slug: String, isLoggedIn: Boolean) = chapters.mapIndexed { i, chapter ->
        chapter.toSChapter(slug, isLoggedIn, isFree = i >= chapters.size - 10)
    }
}

@Serializable
class ChapterDto(
    private val chapterNum: Double,
    private val title: String?,
    private val publishedAt: Instant,
    private val isPremium: Boolean,
    private val officialLockedAt: Instant?,
    val officialUrl: String?,
    private val views: Long,
    @SerialName("_count") private val count: CountDto,
) {
    fun toSChapter(slug: String, isLoggedIn: Boolean, isFree: Boolean): SChapter {
        val number = chapterNum.toString().removeSuffix(".0")
        val isLocked = !isLoggedIn || officialLockedAt != null || (isPremium && !isFree)
        return SChapter(
            url = if (number == "0") "0-0" else number,
            // Most titles only repeat the number: "Chapitre 09", "ch04"
            name = listOfNotNull("Chapitre $number", title?.takeUnless(NUMBER_TITLE_REGEX::matches)).joinToString(" - "),
            number = chapterNum,
            dateUpload = publishedAt.toEpochMilliseconds(),
            contentAccess = if (isLocked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
            note = officialUrl?.let { "Lire sur ${it.siteName()}" },
            stats = SChapter.Stats(views = views, likes = count.likes),
            memo = buildJsonObject {
                put(MEMO_SLUG, slug)
            },
        )
    }
}

@Serializable
class CountDto(val likes: Long)

@Serializable
class ReaderDto(val pages: List<PageDto>)

@Serializable
class PageDto(val imageUrl: String)

@Serializable
class SessionDto(val isLoggedIn: Boolean)

@Serializable
class GenreListDto(val allGenres: List<GenreDto>)

@Serializable
class GenreDto(val name: String)
