package eu.kanade.tachiyomi.extension.all.rawkumame

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class SeriesCardDto(
    private val slug: String,
    private val title: String,
    private val cover: String?,
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = slug
        title = this@SeriesCardDto.title
        thumbnailUrl = cover?.let { baseUrl + it }
    }
}

@Serializable
class SeriesDto(
    private val slug: String,
    private val title: String,
    private val altTitles: List<String>,
    private val cover: String?,
    private val synopsis: String?,
    private val author: String?,
    private val artist: String?,
    private val genres: List<String>,
    private val type: String?,
    private val status: String?,
    private val chapters: List<ChapterDto>,
) {
    fun toSMangaDetails(baseUrl: String) = SManga.create().apply {
        url = slug
        title = this@SeriesDto.title
        thumbnailUrl = cover?.let { baseUrl + it }
        author = this@SeriesDto.author
        artist = this@SeriesDto.artist
        genre = (this@SeriesDto.genres + listOfNotNull(type?.replaceFirstChar { it.uppercase() })).joinToString()
        status = when (this@SeriesDto.status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
        description = buildString {
            synopsis?.let { append(it) }
            if (this@SeriesDto.altTitles.isNotEmpty()) {
                if (isNotEmpty()) append("\n\n")
                append("Alternative titles:\n")
                append(this@SeriesDto.altTitles.joinToString("\n") { "• $it" })
            }
        }
    }

    fun toSChapters(lang: String) = chapters.filter { lang in it.langs }.map { it.toSChapter(slug) }
}

@Serializable
class ChapterDto(
    private val slug: String,
    private val number: Float,
    private val releasedAt: String?,
    private val translatedAt: String?,
    val langs: List<String>,
) {
    fun toSChapter(mangaSlug: String) = SChapter.create().apply {
        url = "$mangaSlug/$slug"
        name = "Chapter ${this@ChapterDto.number.toString().removeSuffix(".0")}"
        chapterNumber = this@ChapterDto.number
        dateUpload = Instant.tryParse(translatedAt ?: releasedAt)
    }
}

// fonts is required so the next.js lookup skips the series chapter entries, which also have pages
@Serializable
class ReaderChapterDto(
    val pages: List<ReaderPageDto>,
    val fonts: List<String>,
)

@Serializable
class ReaderPageDto(
    val url: String,
    val width: Float,
    val height: Float,
    val text: Map<String, String>,
)

@Serializable
class PageOverlay(
    val width: Float,
    val height: Float,
    val svg: String,
)
