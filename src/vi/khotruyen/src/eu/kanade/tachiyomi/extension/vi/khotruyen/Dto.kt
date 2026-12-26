package eu.kanade.tachiyomi.extension.vi.khotruyen

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Serializable
class StoryListResponse(
    val data: List<StoryDto>,
    val meta: PageMetaDto,
)

@Serializable
class PageMetaDto(
    val page: Int,
    val totalPages: Int,
)

@Serializable
class StoryDto(
    val isAdult: Boolean,
    private val type: String,
    private val slug: String,
    private val title: String,
    private val cover: String?,
    private val author: String?,
    private val status: String?,
    private val taxonomies: List<TaxonomyDto>?,
    private val contributors: List<ContributorDto>?,
    private val chapters: List<ChapterDto>?,
    private val description: String?,
    private val views: Long?,
    private val rating: Double?,
    private val votes: Int?,
) {
    /** Image stories carry page images; the API's `novel` type is text only. */
    fun isImageStory(): Boolean = type == "manga"

    fun toSManga(assetBaseUrl: String): SManga {
        val authors = contributors.orEmpty().filter { it.role == "author" }.joinToString { it.name }.takeIf { it.isNotEmpty() }
        val artists = contributors.orEmpty().filter { it.role == "artist" }.joinToString { it.name }.takeIf { it.isNotEmpty() }
        val storyGenres = genres()
        val genreNames = storyGenres.map { it.name }

        return SManga(
            url = "/$MANGA_PATH/$slug",
            title = title,
            thumbnailUrl = cover?.let { assetBaseUrl + it },
            author = authors ?: this@StoryDto.author?.takeIf(String::isNotBlank),
            artist = artists,
            genres = genreNames,
            originalLanguage = taxonomies.orEmpty()
                .firstOrNull { it.group == "content-type" }
                ?.name
                ?.let { comicTypeLanguage(it) },
            contentRating = if (isAdult) SManga.ContentRating.Adults else null,
            status = this@StoryDto.status.toStatus(),
            description = buildDescription(),
            rating = this@StoryDto.rating
                ?.takeIf { it > 0 && (this@StoryDto.votes ?: 0) > 0 }
                ?.let { SManga.Rating.of(it, 5, this@StoryDto.votes) },
            stats = SManga.Stats(views = this@StoryDto.views),
            extraInfo = listOfNotNull(
                translatorNames().takeIf { it.isNotEmpty() }
                    ?.let { SManga.ExtraInfo("Nhóm dịch", it) },
            ),
            memo = buildJsonObject {
                storyGenres.firstOrNull()?.let { put(GENRE_MEMO, it.slug) }
            },
        )
    }

    fun translatorNames(): List<String> = contributors.orEmpty()
        .filter { it.role == "group" || it.role == "translator" }
        .map { it.name.trim() }
        .filter { it.isNotEmpty() }
        .distinct()

    fun toSChapters(): List<SChapter> = chapters.orEmpty()
        .filter { it.mediaType == "image" }
        .map { it.toSChapter(slug, translatorNames()) }

    fun toPages(chapterSlug: String, assetBaseUrl: String): List<Page> = chapters.orEmpty()
        .firstOrNull { it.slug == chapterSlug }
        ?.toPages(assetBaseUrl)
        .orEmpty()

    fun genreSlugs(): List<String> = genres().map { it.slug }

    private fun genres(): List<TaxonomyDto> = taxonomies.orEmpty().filter { it.group == "genre" }

    private fun buildDescription(): String? = MarkdownDescription.Builder()
        .description(description?.replace(paragraphBreakRegex, "\n\n"))
        .build()
}

@Serializable
class TaxonomyDto(
    val group: String,
    val slug: String,
    val name: String,
)

@Serializable
class ContributorDto(
    val role: String,
    val name: String,
)

@Serializable
class ChapterDto(
    val slug: String,
    private val title: String,
    val mediaType: String?,
    private val num: Double?,
    private val updatedAt: String?,
    private val pages: List<PageDto>?,
) {
    fun toSChapter(storySlug: String, scanlators: List<String>): SChapter = SChapter(
        url = "/$MANGA_PATH/$storySlug/chuong/$slug",
        name = title,
        number = num ?: Double.NaN,
        scanlators = scanlators,
        dateUpload = updatedAt?.let { chapterDateFormat.tryParseDateTime(it, chapterZone) } ?: 0L,
    )

    fun toPages(assetBaseUrl: String): List<Page> = pages.orEmpty()
        .sortedBy { it.index }
        .mapIndexed { index, page -> Page(index, imageUrl = assetBaseUrl + page.url) }
}

@Serializable
class PageDto(
    val index: Int,
    val url: String,
)

@Serializable
class GenreListResponse(
    val data: List<Genre>,
    val meta: PageMetaDto,
)

@Serializable
class Genre(
    val name: String,
    val slug: String,
)

/** Cached filter data: every genre plus the slugs that actually have stories per rating. */
@Serializable
class FilterData(
    val genres: List<Genre>,
    val safe: List<String>,
    val adult: List<String>,
)

internal const val MANGA_PATH = "truyen"
internal const val GENRE_MEMO = "genre"

private fun String?.toStatus(): SManga.Status = when (this) {
    "Đang phát hành" -> SManga.Status.ONGOING
    "Hoàn thành" -> SManga.Status.COMPLETED
    else -> SManga.Status.UNKNOWN
}

private val chapterDateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
private val chapterZone = ZoneId.of("Asia/Ho_Chi_Minh")
private val paragraphBreakRegex = Regex("""\n+""")
