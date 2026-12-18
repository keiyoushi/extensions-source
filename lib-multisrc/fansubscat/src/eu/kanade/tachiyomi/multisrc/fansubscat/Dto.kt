package eu.kanade.tachiyomi.multisrc.fansubscat

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class ResultDto<T>(val result: T)

@Serializable
class MangaDto(
    private val slug: String,
    private val name: String,
    @SerialName("thumbnail_url") private val thumbnailUrl: String,
    private val author: String?,
    private val synopsis: String?,
    private val status: String,
    private val genres: String?,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = name
        thumbnailUrl = this@MangaDto.thumbnailUrl
        author = this@MangaDto.author
        description = synopsis
        status = when {
            this@MangaDto.status.contains("ongoing", ignoreCase = true) -> SManga.Status.ONGOING
            this@MangaDto.status.contains("finished", ignoreCase = true) -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
        genres = this@MangaDto.genres?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
    }
}

@Serializable
class ChapterDto(
    private val id: String,
    private val title: String,
    private val number: Float,
    private val fansub: String,
    private val created: Long,
) {
    fun toSChapter() = SChapter.create().apply {
        url = id
        name = title
        chapterNumber = this@ChapterDto.number
        scanlators = listOf(fansub)
        dateUpload = created
    }
}

@Serializable
class PageDto(private val url: String) {
    fun toPage(index: Int) = Page(index, imageUrl = url)
}
