package eu.kanade.tachiyomi.extension.en.tidalscans

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class SeriesListDto(val series: List<SeriesDto>)

@Serializable
class SeriesDto(
    private val slug: String,
    private val title: String,
    private val cover: CoverDto,
    private val altTitles: List<AltTitleDto>,
    private val creators: List<CreatorDto>,
    // Absent until the series has a chapter
    val updated: String?,
) {
    fun matches(query: String) = (listOf(title) + altTitles.map { it.text } + creators.flatMap { listOfNotNull(it.name, it.native) })
        .any { it.contains(query, ignoreCase = true) }

    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@SeriesDto.title
        thumbnailUrl = cover.webp
    }
}

@Serializable
class LatestDto(private val chapters: List<LatestChapterDto>) {
    fun toSMangaList() = chapters.map { it.series }.distinctBy { it.slug }.map { it.toSManga() }
}

@Serializable
class LatestChapterDto(val series: LatestSeriesDto)

@Serializable
class LatestSeriesDto(
    val slug: String,
    private val title: String,
    private val cover: CoverDto,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@LatestSeriesDto.title
        thumbnailUrl = cover.webp
    }
}

@Serializable
class SeriesDetailsDto(
    private val slug: String,
    private val title: String,
    private val cover: CoverDto,
    private val altTitles: List<AltTitleDto>,
    private val creators: List<CreatorDto>,
    private val status: String,
    private val genres: List<String>,
    private val synopsis: String,
    private val official: List<LinkDto>,
    private val chapterList: List<ChapterDto>,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@SeriesDetailsDto.title
        thumbnailUrl = cover.webp
        // Roles are story, art and original (the novel an adaptation is based on)
        author = creators.filter { it.role != "art" }.map { it.name }.distinct().joinToString()
        artist = creators.filter { it.role == "art" }.map { it.name }.distinct().joinToString()
        description = MarkdownDescription.Builder()
            .description(synopsis)
            .altTitles(this@SeriesDetailsDto.altTitles.map { it.text })
            .links(official.map { it.label to it.url }, label = "Official")
            .build()
        // The API sends genre keys such as "slice-of-life"
        genre = this@SeriesDetailsDto.genres.joinToString { key -> key.replace('-', ' ').replaceFirstChar { it.uppercase() } }
        status = when (this@SeriesDetailsDto.status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "dropped" -> SManga.Status.CANCELLED
            "licensed" -> SManga.Status.LICENSED
            else -> SManga.Status.UNKNOWN
        }
    }

    // Already newest first
    fun toSChapterList() = chapterList.map { it.toSChapter(slug) }
}

@Serializable
class ChapterDto(
    private val number: String,
    private val title: String?,
    private val published: String,
    private val groups: List<String>,
) {
    fun toSChapter(slug: String) = SChapter.create().apply {
        url = "$slug/${this@ChapterDto.number}"
        name = if (title == null) "Chapter ${this@ChapterDto.number}" else "Chapter ${this@ChapterDto.number}: $title"
        chapterNumber = this@ChapterDto.number.toFloat()
        dateUpload = Instant.tryParse(published)
        scanlator = groups.joinToString()
    }
}

@Serializable
class PagesDto(private val images: List<ImageDto>) {
    // Each image is a strip of joined pages, intro and outro cards included, in reading order
    fun toPageList() = images.mapIndexed { index, image ->
        Page(index, imageUrl = image.src.webp.maxBy { it.key.toInt() }.value)
    }
}

@Serializable
class ImageDto(val src: ImageSourcesDto)

// Width to URL
@Serializable
class ImageSourcesDto(val webp: Map<String, String>)

@Serializable
class CoverDto(val webp: String)

@Serializable
class AltTitleDto(val text: String)

@Serializable
class CreatorDto(
    val name: String,
    val native: String?,
    val role: String,
)

@Serializable
class LinkDto(
    val label: String,
    val url: String,
)
