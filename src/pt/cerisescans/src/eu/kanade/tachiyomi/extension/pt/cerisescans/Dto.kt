package eu.kanade.tachiyomi.extension.pt.cerisescans

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

@Serializable
class ComicListDto(
    private val data: List<ComicDto>,
    private val totalPages: Int,
) {
    fun toMangasPage(page: Int, baseUrl: String) = MangasPage(data.map { it.toSManga(baseUrl) }, hasNextPage = page < totalPages)
}

@Serializable
class ComicDto(
    private val slug: String,
    private val title: String,
    private val coverImage: String?,
    private val author: String?,
    private val artist: String?,
    private val description: String?,
    private val genres: List<String>?,
    private val status: String?,
    val lastChapters: List<ChapterDto>,
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = slug
        title = this@ComicDto.title
        thumbnailUrl = coverImage?.let { baseUrl.toHttpUrl().resolve(it)?.toString() }
        author = this@ComicDto.author
        artist = this@ComicDto.artist
        description = this@ComicDto.description
        genres = this@ComicDto.genres.orEmpty()
        status = when (this@ComicDto.status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            "dropped" -> SManga.Status.DROPPED
            else -> SManga.Status.UNKNOWN
        }
    }
}

@Serializable
class ChapterDto(
    private val id: String,
    private val number: String,
    private val title: String,
    private val createdAt: String?,
) {
    fun toSChapter() = SChapter.create().apply {
        url = id
        name = title.ifBlank { "Capítulo ${this@ChapterDto.number.removeSuffix(".0")}" }
        chapterNumber = this@ChapterDto.number.toFloat()
        dateUpload = Instant.tryParse(createdAt)
    }
}
