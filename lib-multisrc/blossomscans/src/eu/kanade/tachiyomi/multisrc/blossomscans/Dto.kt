package eu.kanade.tachiyomi.multisrc.blossomscans

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Clock
import kotlin.time.Instant

@Serializable
class SeriesListResponse(
    val data: List<SeriesDto>,
    val pagination: PaginationDto,
)

@Serializable
class PaginationDto(
    val page: Int,
    val totalPages: Int,
)

@Serializable
class SeriesDto(
    private val id: String,
    private val slug: String,
    private val title: String,
    private val cover: String?,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = slug,
        title = title.trim(),
        thumbnailUrl = cover?.let { baseUrl.resolveImage(it) },
        memo = buildJsonObject { put("id", id) },
    )
}

@Serializable
class SeriesDetailsDto(
    val id: String,
    val slug: String,
    private val title: String,
    private val cover: String?,
    private val synopsis: String?,
    private val altTitle: String?,
    private val originalName: String?,
    private val status: String?,
    private val author: String?,
    private val artist: String?,
    private val adultContent: Boolean = false,
    private val team: List<String>?,
    private val genres: List<GenreDto> = emptyList(),
    val chapters: List<ChapterDto>,
) {
    val scanlators: List<String>
        get() = team.orEmpty()

    private val altTitles: List<String>
        get() = (listOfNotNull(originalName) + altTitle?.split(',', '•', '·').orEmpty())
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(title.trim(), ignoreCase = true) }
            .distinct()

    fun toSManga(baseUrl: String) = SManga(
        url = slug,
        title = title.trim(),
        thumbnailUrl = cover?.let { baseUrl.resolveImage(it) },
        description = MarkdownDescription.Builder()
            .description(synopsis)
            .altTitles(altTitles, "Titres alternatifs")
            .build(),
        author = author,
        artist = artist,
        genres = genres.map { it.name },
        status = when (status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        contentRating = if (adultContent) SManga.ContentRating.Adults else null,
        memo = buildJsonObject { put("id", id) },
    )
}

@Serializable
class GenreDto(
    val name: String,
)

@Serializable
class ChapterDto(
    private val number: Float,
    val chapterId: String,
    private val title: String?,
    private val pages: String,
    private val isPremium: Boolean = false,
    private val freeAt: String?,
    private val publishedAt: String?,
) {
    val isLocked: Boolean
        get() {
            if (!isPremium) {
                return false
            }
            val until = freeAt?.let { Instant.tryParse(it) }?.takeIf { it > 0 } ?: return true
            return Clock.System.now().toEpochMilliseconds() <= until
        }

    fun toSChapter(mangaSlug: String, scanlators: List<String>): SChapter {
        val chapterNumber = number.toString().removeSuffix(".0")
        return SChapter(
            url = chapterId,
            name = buildString {
                if (isLocked) {
                    append("🔒 ")
                }
                append("Chapitre ")
                append(chapterNumber)
                if (title != null) {
                    append(" - ")
                    append(title)
                }
            },
            chapterNumber = number,
            scanlators = scanlators,
            dateUpload = Instant.tryParse(publishedAt),
            memo = buildJsonObject {
                put("mangaSlug", mangaSlug)
                put("number", chapterNumber)
                if (isLocked) {
                    put("locked", true)
                }
            },
        )
    }

    fun pageUrls(baseUrl: String): List<String> = pages.parseAs<List<String>>().map { baseUrl.resolveImage(it) }
}

private fun String.resolveImage(src: String): String = when {
    src.startsWith("http") -> src
    src.startsWith("/") -> this + src
    else -> "$this/$src"
}
