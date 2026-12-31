package eu.kanade.tachiyomi.extension.ja.rawkuma

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import kotlin.time.Instant

@Serializable
class ApiResponse<T>(
    private val data: T?,
    private val status: String?,
    private val message: String?,
    val pagination: PaginationDto?,
) {
    fun requireData(): T {
        if (status != "OK" || data == null) {
            throw Exception(message ?: "Request failed")
        }
        return data
    }
}

@Serializable
class PaginationDto(
    private val currentPage: Int,
    val totalPages: Int,
) {
    val hasNextPage get() = currentPage < totalPages
}

@Serializable
class SeriesItemDto(
    private val slug: String,
    private val title: String,
    private val coverUrl: String?,
) {
    fun toSManga() = SManga(
        url = slug,
        title = Parser.unescapeEntities(title, false),
        thumbnailUrl = coverUrl,
    )
}

@Serializable
class SeriesDetailDto(
    private val slug: String,
    private val title: String,
    private val altTitles: List<String> = emptyList(),
    private val synopsis: String?,
    private val serialization: String?,
    private val status: String?,
    private val type: String?,
    private val releasedYear: Int?,
    private val rating: String?,
    private val views: Long?,
    private val coverUrl: String?,
    private val backdropUrl: String?,
    private val muId: Long?,
    private val authors: List<NamedDto> = emptyList(),
    private val artists: List<NamedDto> = emptyList(),
    private val genres: List<NamedDto> = emptyList(),
) {
    fun toSManga(baseUrl: String) = SManga(
        url = slug,
        title = Parser.unescapeEntities(title, false),
        altTitles = altTitles,
        thumbnailUrl = coverUrl,
        banner = backdropUrl,
        author = authors.takeIf { it.isNotEmpty() }?.joinToString { it.name },
        artist = artists.takeIf { it.isNotEmpty() }?.joinToString { it.name },
        status = when (status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = comicTypeLanguage(type),
        rating = SManga.Rating.of(rating?.toDoubleOrNull()?.takeIf { it > 0 }, 10),
        description = MarkdownDescription.Builder()
            .description(synopsis?.let { Jsoup.parseBodyFragment(it, baseUrl).body() }, keepNewlines = true)
            .build(),
        genres = genres.map { it.name } + listOfNotNull(type?.replaceFirstChar { it.uppercase() }),
        extraInfo = listOf(
            SManga.ExtraInfo("Serialization", serialization),
            SManga.ExtraInfo("Released", releasedYear?.toString()),
        ),
        trackers = SManga.Trackers(mangaUpdates = muId?.toString()),
        stats = SManga.Stats(views = views),
    )
}

@Serializable
class NamedDto(
    val name: String,
)

@Serializable
class GenreDto(
    val name: String,
    val slug: String,
)

// The previous natsuid multisrc persisted manga URLs as JSON blobs holding the slug.
@Serializable
class LegacyMangaUrlDto(
    val slug: String,
)

@Serializable
class ChapterDto(
    private val id: Long,
    private val number: Double,
    private val publishedAt: String?,
    private val views: Long?,
) {
    // Keep the previous natsuid path shape so existing library chapters stay matched.
    fun toSChapter(slug: String): SChapter {
        val numberText = number.toString().removeSuffix(".0")
        return SChapter(
            url = "/manga/$slug/chapter-$numberText.$id/",
            name = "Chapter $numberText",
            number = number,
            dateUpload = Instant.tryParse(publishedAt),
            stats = SChapter.Stats(views = views),
        )
    }
}

@Serializable
class ChapterDetailDto(
    val images: List<ChapterImageDto> = emptyList(),
)

@Serializable
class ChapterImageDto(
    val imageIndex: Int,
    val url: String,
)
