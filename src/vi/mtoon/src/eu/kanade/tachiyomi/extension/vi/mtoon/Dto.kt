package eu.kanade.tachiyomi.extension.vi.mtoon

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

private val WHITESPACE = Regex("""\s+""")

@Serializable
class ComicDto(
    val id: String,
    val slug: String,
    val title: String,
    @SerialName("original_title") val originalTitle: String?,
    val author: String?,
    val artist: String?,
    val synopsis: String?,
    @SerialName("cover_key") val coverKey: String?,
    @SerialName("cover_url") val coverUrl: String?,
    @SerialName("banner_key") val bannerKey: String?,
    @SerialName("banner_url") val bannerUrl: String?,
    val status: String?,
    @SerialName("rating_avg") val ratingAvg: Double?,
    @SerialName("rating_count") val ratingCount: Int?,
    @SerialName("like_count") val likeCount: Long?,
    @SerialName("follow_count") val followCount: Long?,
    @SerialName("view_count") val viewCount: Long?,
    @SerialName("release_year") val releaseYear: Int?,
    @SerialName("is_adult") val isAdult: Boolean?,
    @SerialName("is_explicit") val isExplicit: Boolean,
    @SerialName("published_at") val publishedAt: String?,
    @SerialName("created_at") val createdAt: String?,
    @SerialName("last_chapter_at") val lastChapterAt: String?,
    val groups: GroupDto?,
    @SerialName("comic_genres") val comicGenres: List<ComicGenreDto>,
    @SerialName("comic_tags") val comicTags: List<ComicTagDto>,
)

@Serializable
class ChapterDto(
    val id: String,
    val number: Double,
    val title: String?,
    val label: String?,
    @SerialName("published_at") val publishedAt: String?,
    @SerialName("view_count") val viewCount: Long?,
)

@Serializable
class GroupDto(val name: String?)

@Serializable
class NamedDto(val name: String)

@Serializable
class ComicGenreDto(val genres: NamedDto?)

@Serializable
class ComicTagDto(val tags: NamedDto?)

@Serializable
class IdDto(val id: String)

@Serializable
class NameDto(val name: String)

@Serializable
class PagesResponse(val pages: List<PageDto> = emptyList())

@Serializable
class PageDto(val url: String)

val ComicDto.genresList: List<String> get() = comicGenres.mapNotNull { it.genres?.name }

val ComicDto.tagsList: List<String> get() = comicTags.mapNotNull { it.tags?.name }

val ComicDto.hashtags: List<String>
    get() = (
        genresList.map { "#${it.replace(WHITESPACE, "")}" } +
            tagsList.map { "#$it" }
        ).distinct()

val ComicDto.types: List<String>
    get() {
        val names = (genresList + tagsList).map { it.replace(WHITESPACE, "").lowercase() }
        return listOf("manga", "manhwa", "manhua", "comic")
            .filter { type -> names.any { it.startsWith(type) } }
            .ifEmpty { listOf("other") }
    }

val ComicDto.team: String? get() = groups?.name?.takeIf { it.isNotBlank() }

private fun String.image(key: String?): String? = key?.takeIf { it.isNotBlank() }?.let { "$this/$it" }

fun ComicDto.toSManga(cdnUrl: String): SManga = SManga(
    url = slug,
    title = title,
    altTitles = listOfNotNull(originalTitle?.takeIf { it.isNotBlank() }),
    thumbnailUrl = cdnUrl.image(coverKey) ?: coverUrl?.takeIf { it.isNotBlank() },
    banner = cdnUrl.image(bannerKey) ?: bannerUrl?.takeIf { it.isNotBlank() },
    author = author?.takeIf { it.isNotBlank() },
    artist = artist?.takeIf { it.isNotBlank() },
    status = when (status) {
        "releasing" -> SManga.Status.ONGOING
        "completed" -> SManga.Status.COMPLETED
        "hiatus" -> SManga.Status.ON_HIATUS
        "upcoming" -> SManga.Status.UPCOMING
        else -> SManga.Status.UNKNOWN
    },
    contentRating = when {
        isExplicit -> SManga.ContentRating.Adults
        isAdult == true -> SManga.ContentRating.Mature
        else -> null
    },
    rating = ratingAvg?.takeIf { it > 0 }?.let { SManga.Rating.of(it, 10, ratingCount) },
    description = MarkdownDescription.Builder().description(synopsis).build(),
    genres = (genresList + tagsList).distinct(),
    originalLanguage = (genresList + tagsList).firstNotNullOfOrNull { comicTypeLanguage(it) },
    extraInfo = listOfNotNull(
        team?.let { SManga.ExtraInfo("Nhóm dịch", it) },
        releaseYear?.let { SManga.ExtraInfo("Năm phát hành", it.toString()) },
    ),
    stats = SManga.Stats(views = viewCount, likes = likeCount, followers = followCount),
    memo = buildJsonObject {
        put("comic_id", id)
        team?.let { put("team", it) }
    },
)

fun ChapterDto.toSChapter(slug: String, scanlators: List<String> = emptyList()): SChapter {
    val numberText = number.toString().removeSuffix(".0")
    val chapterLabel = label?.takeIf { it.isNotBlank() } ?: "Chương $numberText"
    val chapterTitle = title?.takeIf { it.isNotBlank() }
    return SChapter(
        url = "/truyen/$slug/chuong-$numberText",
        name = if (chapterTitle == null) chapterLabel else "$chapterLabel: $chapterTitle",
        number = number,
        scanlators = scanlators,
        dateUpload = Instant.tryParse(publishedAt),
        stats = SChapter.Stats(views = viewCount),
        memo = buildJsonObject { put("chapter_id", id) },
    )
}
