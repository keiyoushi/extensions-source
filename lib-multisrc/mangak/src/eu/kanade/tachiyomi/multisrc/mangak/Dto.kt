package eu.kanade.tachiyomi.multisrc.mangak

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.toTrackers
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class DataDto<T>(
    val data: T,
)

@Serializable
class SearchDataDto(
    val items: List<MangaItemDto>,
    val pagination: PaginationDto,
)

@Serializable
class MangaItemDto(
    private val id: String,
    private val name: String,
    private val cover: String?,
    private val slug: String,
) {
    fun toSManga() = SManga(
        url = "/$slug",
        title = name,
        thumbnailUrl = cover,
        memo = buildJsonObject { put("id", id) },
    )
}

@Serializable
class PaginationDto(
    @SerialName("has_next") val hasNext: Boolean,
)

@Serializable
class ChapterDataDto(
    val chapters: List<ChapterItemDto>,
)

@Serializable
class ChapterItemDto(
    private val slug: String,
    private val name: String,
    @SerialName("updated_at") private val updatedAt: String?,
) {
    fun toSChapter(mangaSlug: String) = SChapter(
        url = "/$mangaSlug/$slug",
        name = name,
        dateUpload = Instant.tryParse(updatedAt),
    )
}

@Serializable
class MangaPageDto(
    val pageProps: MangaPagePropsDto,
)

@Serializable
class MangaPagePropsDto(
    val initialManga: InitialMangaDto?,
)

@Serializable
class ChapterPageDto(
    val pageProps: ChapterPagePropsDto,
)

@Serializable
class ChapterPagePropsDto(
    val initialChapter: InitialChapterDto?,
)

@Serializable
class InitialMangaDto(
    val id: String,
    private val name: String,
    private val slug: String,
    private val cover: String?,
    private val summary: String?,
    private val status: String?,
    private val rating: Double?,
    private val ratingsCount: Int?,
    private val releaseDate: String?,
    private val contentRating: String?,
    private val type: EntityDto?,
    private val authors: List<EntityDto>?,
    private val artists: List<EntityDto>?,
    private val demographics: List<EntityDto>?,
    private val formats: List<EntityDto>?,
    private val genres: List<EntityDto>?,
    private val tags: List<EntityDto>?,
    private val altNames: List<EntityDto>?,
    private val trackers: List<TrackerDto>?,
) {
    fun toSManga(includeTags: Boolean, mangaUrl: String = "/$slug") = SManga(
        url = mangaUrl,
        title = name,
        thumbnailUrl = cover,
        author = authors.orEmpty().joinToString { it.name }.ifEmpty { null },
        artist = artists.orEmpty().joinToString { it.name }.ifEmpty { null },
        genres = buildList {
            type?.name?.takeIf { it != "other" }?.let { add(it.replaceFirstChar(Char::uppercase)) }
            addAll((demographics.orEmpty() + formats.orEmpty() + genres.orEmpty()).map { it.name })
            if (includeTags) {
                addAll(tags.orEmpty().map { it.name })
            }
        }.distinctBy { it.lowercase() },
        originalLanguage = comicTypeLanguage(type?.name),
        status = when (status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        description = MarkdownDescription.Builder()
            .markdown(summary)
            .build(),
        extraInfo = listOf(
            SManga.ExtraInfo("Released", releaseDate),
            SManga.ExtraInfo("Content Rating", contentRating?.replaceFirstChar(Char::uppercase)),
        ),
        contentRating = when (contentRating) {
            "safe" -> SManga.ContentRating.Everyone
            "suggestive" -> SManga.ContentRating.Teen
            "erotica" -> SManga.ContentRating.Mature
            "pornographic" -> SManga.ContentRating.Adults
            else -> null
        },
        rating = SManga.Rating.of(rating.takeIf { (ratingsCount ?: 0) > 0 }, max = 5, votes = ratingsCount),
        altTitles = altNames.orEmpty().map { it.name }.filter { it != name },
        externalLinks = trackers.orEmpty().map { SManga.ExternalLink(TRACKER_NAMES[it.slug] ?: it.slug, it.url) },
        trackers = trackers.orEmpty().map { it.url }.toTrackers(),
        memo = buildJsonObject { put("id", id) },
    )
}

@Serializable
class EntityDto(
    val name: String,
)

@Serializable
class TrackerDto(
    val slug: String,
    val url: String,
)

@Serializable
class InitialChapterDto(
    val images: List<String> = emptyList(),
    val pages: List<ChapterPageDtoItem> = emptyList(),
)

@Serializable
class ChapterPageDtoItem(
    val url: String,
)

@Serializable
class GenreDataDto(
    val items: List<GenreItemDto>,
)

@Serializable
class GenreItemDto(
    val name: String,
    val slug: String,
)

private val TRACKER_NAMES = mapOf(
    "anilist" to "AniList",
    "mal" to "MyAnimeList",
    "mangadex" to "MangaDex",
    "mangaupdates" to "MangaUpdates",
    "mangabaka" to "MangaBaka",
)
