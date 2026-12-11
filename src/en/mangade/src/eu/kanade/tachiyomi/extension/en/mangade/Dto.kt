package eu.kanade.tachiyomi.extension.en.mangade

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.format.DateTimeFormatter

@Serializable
class PayloadDto<T>(
    val data: T,
)

@Serializable
class MangaListPageDto(
    private val list: List<MangaDto>,
    private val totalPage: Int,
    private val page: String,
) {
    fun toMangasPage(): MangasPage {
        val mangas = list.map { it.toSManga() }
        return MangasPage(mangas, page.toInt() < totalPage)
    }
}

@Serializable
class MangaDto(
    private val id: String,
    private val name: String,
    private val slug: String? = null,
    private val image: String,
    private val description: String? = null,
    @SerialName("genre_names") private val genreNames: String? = null,
    private val status: String? = null,
    @SerialName("news_chapters") private val newsChapters: List<ChapterDto> = emptyList(),
) {
    fun toSManga() = SManga.create().apply {
        title = name
        thumbnailUrl = image
        url = "/$slug?mid=$id"
        description = this@MangaDto.description
        genres = genreNames?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        status = when (this@MangaDto.status) {
            "Ongoing", "Releasing" -> SManga.Status.ONGOING
            "Completed" -> SManga.Status.COMPLETED
            "On Hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
    }

    fun toSChapterList(dateFormat: DateTimeFormatter): List<SChapter> = newsChapters.map { it.toSChapter(id, slug, dateFormat) }
}

@Serializable
class ChapterDto(
    private val id: String,
    private val name: String,
    private val slug: String? = null,
    @SerialName("chapter_number") private val chapterNumber: String? = null,
    @SerialName("published_date") private val publishedDate: String? = null,
    @SerialName("chapter_images") private val chapterImages: List<PageDto> = emptyList(),
) {
    fun toSChapter(mangaId: String, mangaSlug: String?, dateFormat: DateTimeFormatter) = SChapter.create().apply {
        name = this@ChapterDto.name
        chapterNumber = this@ChapterDto.chapterNumber?.toFloatOrNull() ?: -1f
        url = "/$mangaSlug/$slug?cid=$id&mid=$mangaId"
        dateUpload = dateFormat.tryParseDateTime(publishedDate)
    }

    fun toPageList(): List<Page> = chapterImages.mapIndexed { index, pageDto ->
        pageDto.toPage(index)
    }
}

@Serializable
class PageDto(
    private val image: String,
) {
    fun toPage(index: Int) = Page(index, imageUrl = image)
}

@Serializable
class GenreListPageDto(
    val genres: List<GenreDto>,
)

@Serializable
class GenreDto(
    val id: String,
    val name: String,
)
