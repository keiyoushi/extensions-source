package eu.kanade.tachiyomi.extension.id.komikdex

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

const val MANGA_ID = "mangaId"

private const val IMAGE_URL = "https://cdn3.alterkaiscans.my.id/komikdex-uploads"

// The genres behind the site's 17+ warning
private val MATURE_GENRES = setOf("Ecchi", "Adult", "Mature", "Smut", "Hentai", "Erotica", "NSFW")

private val NUMBER_ONLY_REGEX = Regex("""(?:ch(?:apter|\.)?\s*)?[\d.]+""", RegexOption.IGNORE_CASE)

@Serializable
class DataDto<T>(
    val data: T,
)

@Serializable
class NameDto(
    val name: String,
)

@Serializable
class RankedMangaDto(
    val manga: MangaDto,
)

@Serializable
class MangaListDto(
    private val data: List<MangaDto>,
    private val meta: MetaDto,
) {
    fun toMangasPage() = MangasPage(data.map { it.toSManga() }, meta.page < meta.totalPages)
}

@Serializable
class MetaDto(
    val page: Int,
    val totalPages: Int,
)

@Serializable
class CountDto(
    // The lists only count chapters
    val views: Long?,
)

@Serializable
class MangaDto(
    private val id: String,
    private val title: String,
    private val alternativeTitles: List<String>,
    private val description: String?,
    private val genres: List<String>,
    private val status: String,
    private val covers: List<String>,
    private val score: Double,
    private val ratingCount: Int,
    private val malId: Int?,
    private val anilistId: Int?,
    // Only on the series page
    private val author: NameDto?,
    private val chapters: List<ChapterDto>?,
    @SerialName("_count") private val count: CountDto?,
) {
    fun toSManga() = SManga(
        url = id,
        title = title,
        altTitles = alternativeTitles,
        thumbnailUrl = covers.firstOrNull()?.let { "$IMAGE_URL/$it" },
        author = author?.name,
        status = when (status) {
            "ONGOING" -> SManga.Status.ONGOING
            "COMPLETED" -> SManga.Status.COMPLETED
            "HIATUS" -> SManga.Status.ON_HIATUS
            "CANCELLED" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = genres.firstNotNullOfOrNull(::comicTypeLanguage),
        contentRating = if (genres.any { it in MATURE_GENRES }) SManga.ContentRating.Mature else null,
        rating = SManga.Rating.of(score, max = 10, votes = ratingCount),
        description = MarkdownDescription.Builder().description(description).build(),
        genres = genres,
        trackers = SManga.Trackers(aniList = anilistId?.toString(), myAnimeList = malId?.toString()),
        stats = SManga.Stats(views = count?.views),
        readingMode = if ("Vertical" in genres) SManga.ReadingMode.LongStrip else null,
    )

    fun toSChapterList() = chapters!!.sortedByDescending { it.number }.map { it.toSChapter(id) }
}

@Serializable
class ChapterDto(
    private val id: String,
    private val title: String,
    val number: Double,
    private val group: NameDto,
    private val createdAt: String,
    @SerialName("_count") private val count: CountDto,
) {
    fun toSChapter(mangaId: String) = SChapter(
        url = id,
        name = if (NUMBER_ONLY_REGEX.matches(title)) title else "Ch. ${number.toString().removeSuffix(".0")}: $title",
        number = number,
        scanlators = listOf(group.name),
        dateUpload = Instant.parse(createdAt).toEpochMilliseconds(),
        stats = SChapter.Stats(views = count.views),
        memo = buildJsonObject { put(MANGA_ID, mangaId) },
    )
}

@Serializable
class PagesDto(
    private val images: List<String>,
) {
    fun toPageList() = images.mapIndexed { i, path -> Page(i, imageUrl = "$IMAGE_URL/$path") }
}
