package eu.kanade.tachiyomi.extension.id.komiku

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.escapeMarkdown
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class ComicListDto(
    val items: List<ComicDto>,
    private val page: Int,
    @SerialName("per_page") private val perPage: Int,
    private val total: Int,
) {
    fun hasNextPage() = page * perPage < total
}

@Serializable
class ComicResponseDto(
    val comic: ComicDto,
)

@Serializable
class ComicDto(
    val slug: String,
    val title: String,
    private val thumbnail: ThumbnailDto?,
    private val status: TermDto?,
    private val type: TermDto?,
    private val genres: List<TermDto> = emptyList(),
    @SerialName("alt_titles") private val altTitles: List<String> = emptyList(),
    private val synopsis: String?,
    private val stats: StatsDto?,
) {
    fun toSManga() = SManga(
        url = "/manga/$slug/",
        title = title,
        altTitles = altTitles,
        thumbnailUrl = thumbnail?.variants?.values?.firstOrNull(),
        status = when (status?.slug) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = comicTypeLanguage(type?.slug),
        rating = SManga.Rating.of(stats?.ratingAvg, 5, stats?.ratingCount),
        description = synopsis?.escapeMarkdown(),
        genres = listOfNotNull(type?.name) + genres.map { it.name },
        stats = SManga.Stats(views = stats?.viewsTotal, followers = stats?.bookmarksCount),
    )
}

@Serializable
class ThumbnailDto(
    val variants: Map<String, String> = emptyMap(),
)

@Serializable
class StatsDto(
    @SerialName("views_total") val viewsTotal: Long?,
    @SerialName("bookmarks_count") val bookmarksCount: Long?,
    @SerialName("rating_avg") val ratingAvg: Double?,
    @SerialName("rating_count") val ratingCount: Int?,
)

@Serializable
class TermDto(
    val name: String,
    val slug: String,
    @SerialName("object_count") val objectCount: Int = 0,
)

@Serializable
class TaxonomyDto(
    val key: String,
    val label: String,
    val terms: List<TermDto>,
)

@Serializable
class ChapterListDto(
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    private val number: Double,
    private val slug: String,
    @SerialName("published_at") private val publishedAt: String?,
) {
    // The url keeps the format of the old site ("/<comic>-chapter-92-2/"), so stored chapters stay matched
    fun toSChapter(comicSlug: String) = SChapter(
        url = "/$comicSlug-${slug.replace('.', '-')}/",
        name = "Chapter ${slug.removePrefix("chapter-")}",
        number = number,
        dateUpload = Instant.tryParse(publishedAt),
    )
}

@Serializable
class PageListDto(
    private val pages: List<PageDto>,
) {
    fun toPageList() = pages.mapIndexed { index, page -> Page(index, imageUrl = page.src) }
}

@Serializable
class PageDto(
    val src: String,
)
