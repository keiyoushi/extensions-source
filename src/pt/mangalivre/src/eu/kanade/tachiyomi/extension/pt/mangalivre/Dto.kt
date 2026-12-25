package eu.kanade.tachiyomi.extension.pt.mangalivre

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.obj
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.Serializable
import java.text.Normalizer

@Serializable
class WrapperDto(
    val mangas: List<MangaDto>,
    private val pagination: PaginationDto,
) {
    val hasNextPage get() = pagination.hasNextPage
}

@Serializable
class PaginationDto(
    val hasNextPage: Boolean,
)

@Serializable
class GenresDto(
    val genres: List<String>?,
)

@Serializable
class MangaDto(
    private val id: String,
    private val title: String,
    private val coverUrl: String?,
    private val type: String?,
    private val authors: List<String>?,
    private val artists: List<String>?,
    private val genres: List<String>?,
    private val description: String?,
    private val alternativeTitle: String?,
    private val rating: Double?,
    private val voteCount: Int?,
    private val viewCount: Long?,
    private val releaseYear: String?,
    private val chapters: List<ChapterDto>?,
    private val status: String?,
    private val adultOnly: Boolean?,
) {
    fun toSManga(useAlternativeTitle: Boolean): SManga {
        val shownTitle = alternativeTitle?.takeIf { useAlternativeTitle && it.isNotBlank() } ?: title
        return SManga(
            url = id,
            title = shownTitle,
            thumbnailUrl = coverUrl,
            author = authors?.joinToString(),
            artist = artists?.joinToString(),
            genres = (listOfNotNull(type) + genres.orEmpty()).distinct(),
            status = when (status?.lowercase()) {
                "ongoing" -> SManga.Status.ONGOING
                "completed" -> SManga.Status.COMPLETED
                "hiatus" -> SManga.Status.ON_HIATUS
                "canceled" -> SManga.Status.CANCELLED
                else -> SManga.Status.UNKNOWN
            },
            altTitles = listOfNotNull(alternativeTitle, title) - shownTitle,
            contentRating = SManga.ContentRating.Adults.takeIf { adultOnly == true },
            rating = SManga.Rating.of(rating?.takeIf { voteCount != 0 }, max = 5, votes = voteCount),
            stats = SManga.Stats(views = viewCount),
            extraInfo = listOf(SManga.ExtraInfo("Ano", releaseYear)),
            originalLanguage = when (type) {
                "Manga" -> "ja"
                "Manhwa" -> "ko"
                "Manhua" -> "zh"
                else -> null
            },
            description = MarkdownDescription.Builder().description(description).build(),
        )
    }

    fun toSChapterList(): List<SChapter> = chapters.orEmpty().map { it.toSChapter(slug, id) }

    private val slug get() = Normalizer.normalize(title, Normalizer.Form.NFD)
        .replace(MARKS_REGEX, "")
        .lowercase()
        .replace(NON_ALPHA_REGEX, "-")
        .trim('-')

    companion object {
        private val MARKS_REGEX = """\p{InCombiningDiacriticalMarks}+""".toRegex()
        private val NON_ALPHA_REGEX = """[^a-z0-9]+""".toRegex()
    }
}

@Serializable
class ChapterReferenceDto(
    val mangaId: String,
    val chapterId: String,
)

@Serializable
class ReaderAccessRequestDto(
    private val mangaId: String,
    private val chapterId: String,
    private val turnstileToken: String?,
    private val startPage: Int?,
)

@Serializable
class ReaderAccessDto(
    val chapter: ReaderChapterDto,
    val firstHandle: ReaderHandleDto?,
)

@Serializable
class ReaderChapterDto(
    val pageCount: Int,
    val pages: List<String>?,
)

@Serializable
class ReaderHandleDto(
    val token: String,
    val pageNumber: Int,
)

@Serializable
class ReaderPageDto(
    val imageUrl: String,
    val nextHandle: ReaderHandleDto?,
)

@Serializable
class ReaderAccessErrorDto(
    val error: String,
    val requiresTurnstile: Boolean = false,
)

@Serializable
class ChapterDto(
    private val id: String,
    private val number: String,
    private val label: String?,
    private val timestamp: Long,
) {
    fun toSChapter(slug: String, mangaId: String) = SChapter(
        url = "/$slug/$number",
        name = listOfNotNull("Capítulo $number", label).joinToString(" "),
        dateUpload = timestamp,
        number = number.toDoubleOrNull() ?: Double.NaN,
        memo = ChapterReferenceDto(mangaId, id).toJsonElement().obj,
    )
}
