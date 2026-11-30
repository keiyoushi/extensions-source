package eu.kanade.tachiyomi.extension.ar.mangacloud

import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class MangaDto(
    private val title: String?,
    private val coverImage: String?,
    private val description: String?,
    private val author: String?,
    private val artist: String?,
    val genres: List<String> = emptyList(),
    val status: String?,
    private val alternativeTitles: List<String> = emptyList(),
) {
    fun matches(query: String): Boolean = title?.contains(query, ignoreCase = true) == true ||
        alternativeTitles.any { it.contains(query, ignoreCase = true) } ||
        genres.any { it.contains(query, ignoreCase = true) } ||
        description?.contains(query, ignoreCase = true) == true

    fun toSManga(id: String): SManga? = SManga.create().apply {
        url = id
        title = this@MangaDto.title ?: return null
        thumbnail_url = coverImage
        description = MarkdownDescription.Builder()
            .description(this@MangaDto.description)
            .altTitles(alternativeTitles.filterNot { it == this@MangaDto.title })
            .build()
        author = this@MangaDto.author
        artist = this@MangaDto.artist
        genre = this@MangaDto.genres.joinToString()
        status = when (this@MangaDto.status) {
            "مستمر" -> SManga.ONGOING
            "مكتمل" -> SManga.COMPLETED
            "متروك", "متروكة" -> SManga.CANCELLED
            "معلق" -> SManga.ON_HIATUS
            else -> SManga.UNKNOWN
        }
        initialized = true
    }
}

@Serializable
class GenresDto(val genres: List<String> = emptyList())

@Serializable
class ChapterDto(
    private val chapterNumber: Float?,
    private val updatedAt: String?,
) {
    fun toSChapter(mangaId: String, id: String) = SChapter.create().apply {
        url = "$mangaId/chapters/$id"
        name = "الفصل $id"
        chapterNumber?.let { chapter_number = it }
        date_upload = Instant.tryParse(updatedAt)
    }
}

@Serializable
class PagesDto(private val pages: List<String> = emptyList()) {
    fun toPages() = pages.mapIndexed { index, url -> Page(index, imageUrl = url) }
}
