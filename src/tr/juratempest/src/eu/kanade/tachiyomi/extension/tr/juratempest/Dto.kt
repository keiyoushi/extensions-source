package eu.kanade.tachiyomi.extension.tr.juratempest

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class MangaListDto(
    val items: List<MangaDto>,
    val nextCursor: String?,
)

@Serializable
class MangaDto(
    val slug: String,
    private val title: String,
    private val altTitles: List<String>,
    private val description: String?,
    private val coverUrl: String?,
    private val bannerUrl: String?,
    private val status: String,
    private val translationStatus: String?,
    private val author: String?,
    private val artist: String?,
    private val year: Int?,
    private val views: Long?,
    private val schedule: String?,
    private val ageRating: String?,
    private val kind: String,
    private val demographic: String?,
    private val tags: List<GenreDto> = emptyList(),
) {
    fun toSManga(baseUrl: String) = SManga(
        url = slug,
        title = title,
        thumbnailUrl = coverUrl?.let { baseUrl + it },
    )

    fun toSMangaDetails(baseUrl: String) = SManga(
        url = slug,
        title = title,
        altTitles = altTitles,
        thumbnailUrl = coverUrl?.let { baseUrl + it },
        banner = bannerUrl?.let { baseUrl + it },
        author = author,
        artist = artist,
        status = when {
            translationStatus == "dropped" -> SManga.Status.DROPPED
            status == "ongoing" -> SManga.Status.ONGOING
            status == "completed" -> SManga.Status.COMPLETED
            status == "hiatus" -> SManga.Status.ON_HIATUS
            status == "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        contentRating = when (ageRating) {
            "all" -> SManga.ContentRating.Everyone
            "13+" -> SManga.ContentRating.Teen
            "16+" -> SManga.ContentRating.Mature
            "18+" -> SManga.ContentRating.Adults
            else -> null
        },
        description = MarkdownDescription.Builder().description(description).build(),
        genres = listOfNotNull(kindNames[kind], demographicNames[demographic], ageRatingNames[ageRating]) +
            tags.map { it.turkishName },
        stats = SManga.Stats(views = views),
        extraInfo = listOf(
            SManga.ExtraInfo("Yayın yılı", year?.toString()),
            SManga.ExtraInfo("Yayın takvimi", scheduleNames[schedule]),
            SManga.ExtraInfo("Çeviri", translationStatusNames[translationStatus]),
        ),
        originalLanguage = originalLanguages[kind],
    )
}

@Serializable
class GenreDto(
    val slug: String,
    private val name: String,
) {
    val turkishName get() = genreNames[slug] ?: name
}

@Serializable
class ChapterDto(
    private val number: Double,
    private val title: String?,
    private val publishedAt: String,
) {
    fun toSChapter(mangaSlug: String): SChapter {
        val number = number.toString().removeSuffix(".0")
        return SChapter(
            url = "$mangaSlug/$number",
            name = if (title.isNullOrEmpty()) "Bölüm $number" else "Bölüm $number - $title",
            number = this.number,
            dateUpload = Instant.tryParse(publishedAt),
        )
    }
}

@Serializable
class ReaderDto(
    private val pages: List<PageDto>,
) {
    fun imageUrls(baseUrl: String): List<String> = pages.flatMap { it.segments }.map { baseUrl + it.url }
}

@Serializable
class PageDto(
    val segments: List<SegmentDto>,
)

@Serializable
class SegmentDto(
    val url: String,
)

@Serializable
class ChapterKeyRequest(
    private val publicKey: String,
    private val pass: String?,
    private val turnstile: String?,
)

@Serializable
class ChapterKeyErrorDto(
    val humanCheck: String?,
)

@Serializable
class ChapterKeyDto(
    val serverPublicKey: String,
    val iv: String,
    val wrappedKey: String,
    val readerPass: String,
    val pass: String?,
)
