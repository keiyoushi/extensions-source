package eu.kanade.tachiyomi.extension.pt.argoscomics

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Locale

@Serializable
class MangasListDto(
    private val projects: List<MangaDto>,
    private val pagination: PaginationDto,
) {
    fun toMangasPage() = MangasPage(projects.map(MangaDto::toSManga), pagination.hasNextPage)

    @Serializable
    class PaginationDto(
        val hasNextPage: Boolean,
    )
}

@Serializable
class LatestMangas(
    private val lastUpdates: List<MangaDto>,
) {
    fun toMangasPage() = MangasPage(lastUpdates.map(MangaDto::toSManga), false)
}

@Serializable
open class MangaDto(
    private val id: String,
    private val title: String,
    @SerialName("cover_image")
    private val thumbnail: String,
    @SerialName("link")
    private val slug: String,
    private val status: String = "",
) {
    fun toSManga() = SManga.create().apply {
        this.title = this@MangaDto.title
        this.thumbnailUrl = this@MangaDto.thumbnail
        this.url = "/${this@MangaDto.id}/${this@MangaDto.slug}"
        this.status = when (this@MangaDto.status.lowercase()) {
            "active", "up_to_date" -> SManga.Status.ONGOING
            "hiatus" -> SManga.Status.ON_HIATUS
            "finished" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
    }
}

@Serializable
class MangaDetailsDto(
    private val title: String,
    @SerialName("alt_titles")
    private val altTitles: List<String> = emptyList(),
    @SerialName("cover_image")
    private val thumbnail: String,
    private val status: String = "",
    @SerialName("synopsis")
    private val description: String,
    private val genders: List<Value> = emptyList(),
    private val artists: List<Value> = emptyList(),
    private val authors: List<Value> = emptyList(),
    val isUpcoming: Boolean? = null,
) {

    fun toSManga() = SManga.create().apply {
        this.title = this@MangaDetailsDto.title
        this.thumbnailUrl = this@MangaDetailsDto.thumbnail
        this.status = when (this@MangaDetailsDto.status.lowercase()) {
            "active", "up_to_date", "coming_soon" -> SManga.Status.ONGOING
            "hiatus" -> SManga.Status.ON_HIATUS
            "finished" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
        this.description = buildString {
            append(this@MangaDetailsDto.description)
            if (this@MangaDetailsDto.altTitles.isNotEmpty()) {
                appendLine("\n\nTitulos alternativos: ${this@MangaDetailsDto.altTitles.joinToString()}")
            }
        }

        genders.joinToString { it.name }.takeIf(String::isNotBlank)?.let { genre = it }
        authors.joinToString { it.name }.takeIf(String::isNotBlank)?.let { author = it }
        artists.joinToString { it.name }.takeIf(String::isNotBlank)?.let { artist = it }
    }

    @Serializable
    class Value(
        val name: String,
    )
}

@Serializable
class VolumeChapterDto(
    @SerialName("groups")
    val volumes: List<ChapterListDto>,
) {
    @Serializable
    class ChapterListDto(
        val chapters: List<ChapterDto>,
    )

    @Serializable
    class ChapterDto(
        val id: String,
        @SerialName("title")
        val number: Float,
        @SerialName("created_at")
        val createdAt: String,
    )

    fun toChapterList(pathSegment: String): List<SChapter> = volumes.flatMap(ChapterListDto::chapters).map {
        SChapter.create().apply {
            name = it.number.toString()
            chapterNumber = it.number
            dateUpload = DATE_FORMAT.tryParse(it.createdAt)
            url = "$pathSegment/capitulo/$chapterNumber"
        }
    }
    companion object {
        private val DATE_FORMAT = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
    }
}

@Serializable
class PagesDto(
    val pages: List<ImageDto>,
) {
    fun toPageList(): List<Page> = pages.mapIndexed { index, image ->
        Page(index, imageUrl = image.src)
    }

    @Serializable
    class ImageDto(
        @SerialName("photo")
        val src: String,
    )
}
