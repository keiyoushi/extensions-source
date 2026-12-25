package eu.kanade.tachiyomi.extension.en.chikari

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class SeriesListDto(
    val items: List<SeriesDto>,
    val total: Int,
)

@Serializable
class SeriesDto(
    private val slug: String,
    private val title: String,
    @SerialName("cover_url") private val coverUrl: String?,
) {
    fun toSManga() = SManga(
        url = "/series/$slug",
        title = title,
        thumbnailUrl = coverUrl,
    )
}

@Serializable
class SeriesDetailsDto(
    private val slug: String,
    private val title: String,
    private val type: String?,
    private val status: String?,
    private val description: String?,
    private val year: Int?,
    @SerialName("cover_url") private val coverUrl: String?,
    private val rating: Double?,
    @SerialName("rating_count") private val ratingCount: Int?,
    private val genres: List<GenreDto>,
    private val authors: List<AuthorDto>,
    @SerialName("alt_titles") private val altTitles: List<String>,
    @SerialName("anilist_id") private val anilistId: Int?,
    @SerialName("mal_id") private val malId: Int?,
    @SerialName("mangaupdates_id") private val mangaUpdatesId: String?,
) {
    fun toSManga(): SManga = SManga(
        url = "/series/$slug",
        title = title,
        altTitles = altTitles,
        thumbnailUrl = coverUrl,
        artist = authors.filter { it.role == "artist" }.joinToString { it.name }.ifEmpty { null },
        author = authors.filter { it.role != "artist" }.joinToString { it.name }.ifEmpty { null },
        status = when (status) {
            "releasing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = comicTypeLanguage(type),
        rating = SManga.Rating.of(rating, max = 10, votes = ratingCount),
        description = MarkdownDescription.Builder()
            .markdown(description)
            .build(),
        genres = (listOfNotNull(type?.replaceFirstChar { it.uppercase() }) + genres.map { it.name }),
        externalLinks = listOf(
            SManga.ExternalLink("AniList", anilistId?.let { "https://anilist.co/manga/$it" }),
            SManga.ExternalLink("MyAnimeList", malId?.let { "https://myanimelist.net/manga/$it" }),
            SManga.ExternalLink("MangaUpdates", mangaUpdatesId?.let { "https://www.mangaupdates.com/series/$it" }),
        ),
        extraInfo = listOf(SManga.ExtraInfo("Year", year?.toString())),
        trackers = SManga.Trackers(
            aniList = anilistId?.toString(),
            mangaUpdates = mangaUpdatesId?.toLongOrNull(36)?.toString(),
            myAnimeList = malId?.toString(),
        ),
    )
}

@Serializable
class GenreDto(val name: String)

@Serializable
class AuthorDto(
    val name: String,
    val role: String,
)

@Serializable
class ChapterListDto(
    val items: List<ChapterDto>,
    val total: Int,
)

@Serializable
class ChapterDto(
    private val number: Double?,
    private val title: String?,
    @SerialName("created_at") private val createdAt: String?,
    private val scans: List<ScanDto>,
) {
    // A chapter some groups translated is listed once per group, as the site's reader offers them
    fun toSChapters(seriesUrl: String): List<SChapter> {
        val token = number?.toString()?.removeSuffix(".0") ?: "oneshot"
        val chapter = SChapter(
            url = "$seriesUrl/$token",
            name = buildString {
                append(if (number == null) "Oneshot" else "Chapter $token")
                // Titles often repeat the number ("Chapter 1 Prologue"), which the site leaves out too
                title?.replace(TITLE_PREFIX_REGEX, "")?.takeIf { it.isNotBlank() }?.let { append(": ", it.trim()) }
            },
            number = number ?: Double.NaN,
            dateUpload = Instant.tryParse(createdAt),
        )
        if (scans.isEmpty()) return listOf(chapter)
        return scans.map { scan ->
            SChapter(
                url = "${chapter.url}?scan=${scan.slug}",
                name = chapter.name,
                number = chapter.number,
                scanlators = listOf(scan.name),
                dateUpload = chapter.dateUpload,
            )
        }
    }

    companion object {
        private val TITLE_PREFIX_REGEX = Regex("""^\s*(?:(?:chapter|ch\.?)\s*[\d.]+\s*[\p{Pd}:.]?\s*|[\d.]+\s*:\s*)""", RegexOption.IGNORE_CASE)
    }
}

@Serializable
class ScanDto(
    val slug: String,
    val name: String,
)

@Serializable
class PagesDto(val pages: List<String>)
