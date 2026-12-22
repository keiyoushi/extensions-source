package eu.kanade.tachiyomi.extension.es.lectormonline

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlin.time.Instant

@Serializable
class SvelteDataDto(
    val location: String?,
    private val nodes: List<SvelteNodeDto>?,
) {
    fun getDataNode(): JsonArray {
        val node = nodes!!.last { it.type == "data" || it.type == "error" }
        return node.data ?: throw Exception(node.error!!.message)
    }
}

@Serializable
class SvelteNodeDto(
    val type: String,
    val data: JsonArray?,
    val error: SvelteErrorDto?,
)

@Serializable
class SvelteErrorDto(
    val message: String,
)

@Serializable
class ComicsPageDto(
    val results: ComicsResultDto,
)

@Serializable
class ComicsResultDto(
    val comics: List<ComicCardDto>,
    private val page: Int,
    private val totalPages: Int,
    val genres: List<String>,
) {
    fun hasNextPage() = page < totalPages
}

@Serializable
class ComicCardDto(
    private val name: String,
    private val urlPath: String,
    private val coverImage: String?,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = urlPath,
        title = name,
        thumbnailUrl = coverImage?.let { readerImageUrl(it, baseUrl) },
    )
}

@Serializable
class ComicPageDto(
    val comic: ComicDto,
    val recommendations: List<RecommendationDto>,
)

@Serializable
class ComicDto(
    private val title: String,
    private val titleAlternative: String?,
    private val author: String?,
    private val artist: String?,
    private val description: String?,
    private val type: String,
    private val coverImage: String?,
    private val status: String?,
    private val comicPath: String,
    private val genres: List<GenreDto>,
    private val comicScans: List<ComicScanDto>,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = comicPath,
        title = title,
        thumbnailUrl = coverImage?.let { readerImageUrl(it, baseUrl) },
        author = author,
        artist = artist,
        description = MarkdownDescription.Builder()
            .description(description)
            .build(),
        altTitles = listOfNotNull(titleAlternative),
        originalLanguage = when (type) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        },
        genres = listOf(
            when (type) {
                "manhwa" -> "Manhwa"
                "manhua" -> "Manhua"
                else -> "Manga"
            },
        ) + genres.map { it.name },
        status = when (status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
    )

    // Each group lists its own chapters; merged newest first, as the site orders each group.
    @Suppress("KeiChapterSort")
    fun toSChapterList() = comicScans
        .flatMap { scan -> scan.chapters.map { it.toSChapter(comicPath, scan.scanGroup.name) } }
        .sortedByDescending { it.chapterNumber }
}

@Serializable
class RecommendationDto(
    private val title: String,
    private val comicPath: String,
    private val coverImage: String?,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = comicPath,
        title = title,
        thumbnailUrl = coverImage?.let { readerImageUrl(it, baseUrl) },
    )
}

@Serializable
class GenreDto(
    val name: String,
)

@Serializable
class ComicScanDto(
    val scanGroup: ScanGroupDto,
    val chapters: List<ChapterDto>,
)

@Serializable
class ScanGroupDto(
    val name: String,
)

@Serializable
class ChapterDto(
    private val id: Int,
    private val chapterNumber: Float,
    private val releaseDate: String?,
) {
    fun toSChapter(comicPath: String, group: String) = SChapter(
        url = "$comicPath/chapters/$id",
        name = "Capítulo ${chapterNumber.toString().removeSuffix(".0")}",
        chapterNumber = chapterNumber,
        scanlators = listOf(group),
        dateUpload = Instant.tryParse(releaseDate),
    )
}

@Serializable
class ChapterPageDto(
    private val chapter: ReaderChapterDto?,
) {
    // A removed chapter redirects to its series page.
    fun toPages(baseUrl: String) = (chapter ?: throw Exception("Capítulo no encontrado, actualiza la lista de capítulos")).urlPages
        .mapIndexed { index, url -> Page(index, imageUrl = readerImageUrl(url, baseUrl)) }
}

@Serializable
class ReaderChapterDto(
    @SerialName("url_pages") val urlPages: List<String>,
)
