package eu.kanade.tachiyomi.extension.es.mangavault

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class SearchResponse(
    val results: List<MangaDto>,
    val hasMore: Boolean,
)

@Serializable
class MangaDto(
    private val slug: String,
    private val title: String,
    @SerialName("cover_url") private val coverUrl: String?,
) {
    fun toSManga() = SManga.create().apply {
        url = "/manga/$slug"
        title = this@MangaDto.title
        thumbnailUrl = coverUrl
    }
}

@Serializable
class ShieldChallenge(
    val nonce: String,
    private val ts: Long,
    val difficulty: Int,
    private val sig: String,
) {
    fun solve(solution: Int) = ShieldSolution(nonce, ts, solution.toString(), sig)
}

@Serializable
class ShieldSolution(
    private val nonce: String,
    private val ts: Long,
    private val sol: String,
    private val sig: String,
)

@Serializable
class SeriesChaptersProps(
    val chaptersToken: String,
)

@Serializable
class ChapterListResponse(
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    @SerialName("chapter_number") private val number: Double,
    private val title: String?,
    @SerialName("created_at") private val createdAt: String?,
) {
    fun toSChapter(mangaUrl: String) = SChapter.create().apply {
        val numberString = this@ChapterDto.number.toString().removeSuffix(".0")
        url = "$mangaUrl/$numberString"
        name = listOfNotNull("Capítulo $numberString", title?.takeIf(String::isNotBlank)).joinToString(": ")
        number = this@ChapterDto.number
        dateUpload = DATE_FORMAT.tryParseDateTime(createdAt, ZoneOffset.UTC)
    }
}

@Serializable
class ReaderProps(
    val readerToken: String,
)

@Serializable
class ReaderPages(
    val pages: List<String>,
)

@Serializable
class ApiError(
    val error: String,
)

@Serializable
class ExplorerProps(
    val genreOptions: List<GenreOption>,
)

@Serializable
class GenreOption(
    val value: String,
    val label: String,
)

private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
