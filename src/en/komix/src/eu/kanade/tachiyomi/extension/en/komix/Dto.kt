package eu.kanade.tachiyomi.extension.en.komix

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import kotlin.time.Instant

@Serializable
class BrowseDto(
    val results: List<BrowseMangaDto>,
    val totalCount: Int,
    val page: Int,
)

@Serializable
class BrowseMangaDto(
    private val title: String,
    private val slug: String,
    @SerialName("cover_image") private val coverImage: String? = null,
) {
    fun toSManga(baseUrl: HttpUrl) = SManga.create().apply {
        url = slug
        title = this@BrowseMangaDto.title.trim()
        thumbnailUrl = coverImage?.let { baseUrl.resolve(it)?.toString() }
    }
}

@Serializable
class GenresDto(
    val allGenres: List<GenreDto>,
)

@Serializable
class GenreDto(
    val slug: String,
    val name: String,
)

@Serializable
class MangaPageDto(
    val manga: MangaDto,
    val chapters: List<ChapterDto>,
    val jsonLd: String? = null,
)

@Serializable
class LdJsonDto(
    @SerialName("@graph") val graph: List<LdNodeDto>? = null,
)

@Serializable
class LdNodeDto(
    @SerialName("@type") val type: String? = null,
    val description: String? = null,
)

@Serializable
class MangaDto(
    private val title: String,
    val slug: String,
    private val author: String? = null,
    private val artist: String? = null,
    private val status: String? = null,
    private val type: String? = null,
    @SerialName("cover_image") private val coverImage: String? = null,
    private val genres: List<GenreDto>? = null,
    @SerialName("alternative_titles") private val alternativeTitles: List<String>? = null,
) {
    fun toSManga(baseUrl: HttpUrl, synopsis: String?) = SManga.create().apply {
        url = slug
        title = this@MangaDto.title.trim()
        author = this@MangaDto.author
        artist = this@MangaDto.artist
        description = synopsis?.trim()?.ifEmpty { null }
        altTitles = alternativeTitles.orEmpty()
        genres = (listOfNotNull(type?.replaceFirstChar(Char::uppercase)) + this@MangaDto.genres.orEmpty().map { it.name })
            .distinct()
        originalLanguage = when (type?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        status = when (this@MangaDto.status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            "dropped" -> SManga.Status.DROPPED
            else -> SManga.Status.UNKNOWN
        }
        thumbnailUrl = coverImage?.let { baseUrl.resolve(it)?.toString() }
    }
}

@Serializable
class ChapterDto(
    @SerialName("chapter_number") private val chapterNumber: Double,
    private val title: String,
    private val group: String? = null,
    @SerialName("created_at") private val createdAt: String? = null,
    @SerialName("release_date") private val releaseDate: String? = null,
) {
    fun toSChapter(baseUrl: HttpUrl, mangaSlug: String) = SChapter.create().apply {
        val chapterUrl = baseUrl.newBuilder()
            .addPathSegment("title")
            .addPathSegment(mangaSlug)
            .addPathSegment("chapter")
            .addPathSegment(this@ChapterDto.chapterNumber.toString().removeSuffix(".0"))
            .apply { group?.let { addQueryParameter("group", it) } }
            .build()
        url = buildString {
            append(chapterUrl.encodedPath)
            chapterUrl.encodedQuery?.let { append('?', it) }
        }
        name = title
        scanlators = listOfNotNull(group?.takeUnless { it == "(none)" })
        dateUpload = Instant.tryParse(releaseDate ?: createdAt)
    }
}

@Serializable
class ReaderPropsDto(
    val chapter: ReaderChapterDto,
)

@Serializable
class ReaderChapterDto(
    val pages: List<PageDto>,
)

@Serializable
class PageDto(
    val enc: String,
)
