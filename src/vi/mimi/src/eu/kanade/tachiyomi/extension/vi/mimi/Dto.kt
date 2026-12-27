package eu.kanade.tachiyomi.extension.vi.mimi

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class DataDto(
    val items: List<MangaDto> = emptyList(),
    val page: Int = 1,
    @SerialName("total_pages")
    val totalPage: Int = 1,
    @SerialName("has_next")
    val hasNext: Boolean = false,
)

@Serializable
class MangaDto(
    private val id: Long,
    private val title: String,
    @SerialName("cover_url")
    private val coverUrl: String?,
    private val description: String?,
    @SerialName("alt_names")
    private val differentNames: List<String> = emptyList(),
    private val authors: List<AuthorAndParodyAndCharacter> = emptyList(),
    private val genres: List<GenreDto> = emptyList(),
    private val parodies: List<AuthorAndParodyAndCharacter> = emptyList(),
    private val characters: List<AuthorAndParodyAndCharacter> = emptyList(),
    private val view: Long?,
    private val follows: Long?,
    @SerialName("total_likes") private val totalLikes: Long?,
    @SerialName("chapter_count") private val chapterCount: Int?,
) {
    fun toSManga(): SManga {
        val genreNames = genres.map { it.name }
        return SManga(
            url = "$id",
            title = title,
            altTitles = differentNames,
            thumbnailUrl = coverUrl,
            author = authors.joinToString { it.name },
            description = description,
            genres = genreNames,
            originalLanguage = genreNames.firstNotNullOfOrNull { keiyoushi.utils.comicTypeLanguage(it) },
            contentRating = SManga.ContentRating.Adults,
            status = SManga.Status.UNKNOWN,
            stats = SManga.Stats(views = view, likes = totalLikes, followers = follows),
            extraInfo = listOfNotNull(
                chapterCount?.let { SManga.ExtraInfo("Số chương", it.toString()) },
                SManga.ExtraInfo("Parody", parodies.map { it.name }).takeIf { parodies.isNotEmpty() },
                SManga.ExtraInfo("Nhân vật", characters.map { it.name }).takeIf { characters.isNotEmpty() },
                SManga.ExtraInfo("Code author", authors.map { it.id.toString() }).takeIf { authors.isNotEmpty() },
                SManga.ExtraInfo("Code manga", "$id"),
            ),
            initialized = true,
        )
    }

    fun toSMangaBasic() = SManga(
        url = "$id",
        title = title,
        thumbnailUrl = coverUrl,
    )
}

@Serializable
class AuthorAndParodyAndCharacter(
    val id: Int?,
    val name: String,
)

@Serializable
class GenreDto(
    val id: Int,
    val name: String,
)

@Serializable
class ChapterDto(
    private val id: Int,
    private val title: String?,
    private val order: Int = 0,
    private val likes: Long?,
    @SerialName("created_at")
    private val createdAt: String?,
) {
    fun toSChapter(mangaId: String): SChapter = SChapter(
        url = "$mangaId/$id",
        name = title?.takeIf { it.isNotBlank() } ?: "Chapter $order",
        number = order.toDouble(),
        dateUpload = dateFormat.tryParseDateTime(createdAt, dateZone),
        stats = SChapter.Stats(likes = likes),
    )
}

private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT)
private val dateZone = ZoneId.of("Asia/Ho_Chi_Minh")

@Serializable
class PageDto(
    private val pages: List<ListPages> = emptyList(),
) {
    fun toPage(): List<Page> = pages.mapIndexed { index, url ->
        Page(index, imageUrl = url.imageUrl)
    }
}

@Serializable
class ListPages(
    @SerialName("image_url")
    val imageUrl: String,
)
