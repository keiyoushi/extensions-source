package eu.kanade.tachiyomi.multisrc.aesir

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.sha256
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

@Serializable
class ResponseDto<T>(
    val data: T,
)

@Serializable
class ComicListDto(
    val data: List<ComicDto>,
    private val meta: MetaDto,
) {
    val hasNextPage get() = meta.page < meta.totalPages
}

@Serializable
class MetaDto(
    val page: Int,
    val totalPages: Int,
)

@Serializable
class ComicDto(
    val slug: String,
    private val title: String,
    private val cover: String?,
    private val altTitles: List<String> = emptyList(),
    private val description: String?,
    private val author: String?,
    private val artist: String?,
    private val type: String?,
    private val year: Int?,
    private val status: String?,
    private val genres: List<GenreDto> = emptyList(),
    val chapters: List<ChapterDto> = emptyList(),
) {
    fun toSManga(cdnUrl: String) = SManga.create().apply {
        url = "/comic/$slug"
        title = this@ComicDto.title
        thumbnailUrl = cover?.let { cdnUrl.toHttpUrl().newBuilder().addPathSegments(it).build().toString() }
        author = this@ComicDto.author
        artist = this@ComicDto.artist
        description = MarkdownDescription.Builder()
            .description(this@ComicDto.description)
            .field("Year", year?.toString())
            .altTitles(this@ComicDto.altTitles)
            .build()
        genre = (listOfNotNull(type?.lowercase()?.replaceFirstChar(Char::uppercase)) + this@ComicDto.genres.map { it.name })
            .joinToString()
            .ifEmpty { null }
        status = when (this@ComicDto.status) {
            "ONGOING" -> SManga.Status.ONGOING
            "END" -> SManga.Status.COMPLETED
            "END_SEASON" -> SManga.Status.ON_HIATUS
            "DROP" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }
}

@Serializable
class GenreDto(
    val name: String,
    val slug: String,
)

@Serializable
class ChapterDto(
    val id: String,
    val number: String,
    private val title: String?,
    private val isLocked: Boolean = false,
    private val publishedAt: String?,
) {
    fun toSChapter(chapterUrl: String) = SChapter.create().apply {
        url = chapterUrl
        name = buildString {
            if (isLocked) append("🔒 ")
            append("Chapter ")
            append(this@ChapterDto.number)
            title?.takeIf(String::isNotBlank)?.let { append(": ").append(it) }
        }
        this@ChapterDto.number.toFloatOrNull()?.let { chapterNumber = it }
        dateUpload = Instant.tryParse(publishedAt)
    }
}

@Serializable
class ChallengeDto(
    val challenge: String,
    private val salt: String,
    private val difficulty: Int,
) {
    // Proof of work from the site's reader: the first base-36 counter whose SHA-256 of "salt:counter" starts with
    // `difficulty` zero hex digits
    fun solve(): String = (0 until 200_000).asSequence().map { it.toString(36) }.first { nonce ->
        val digest = "$salt:$nonce".sha256()
        (0 until difficulty).all { digit ->
            val byte = digest[digit / 2].toInt() and 0xFF
            (if (digit % 2 == 0) byte ushr 4 else byte and 0x0F) == 0
        }
    }
}

@Serializable
class ManifestRequestDto(
    private val chapterId: String,
    private val challenge: String,
    private val powNonce: String,
)

@Serializable
class ReaderDto(
    val locked: Boolean,
    val readerTicket: String,
    val pages: List<PageDto>,
)

@Serializable
class PageDto(
    val order: Int,
    val token: String,
    val scrambleSeed: String?,
)
