package eu.kanade.tachiyomi.extension.tr.sleptmanga

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class SeriesDto(
    private val name: String,
    private val chapters: List<ChapterDto>,
    private val description: String? = null,
    private val cover: String? = null,
    private val genres: List<String> = emptyList(),
    private val status: String? = null,
    private val owner: OwnerDto? = null,
) {
    fun toSManga(manga: SManga, baseUrl: String) = manga.apply {
        title = name
        this.description = this@SeriesDto.description
        cover?.takeIf { it.isNotEmpty() }?.let {
            thumbnailUrl = if (it.startsWith("http")) it else baseUrl + it
        }
        this.status = when (this@SeriesDto.status) {
            "Devam Ediyor" -> SManga.Status.ONGOING
            "Tamamlandı" -> SManga.Status.COMPLETED
            "Ara Verildi" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
        genres = this@SeriesDto.genres
        originalLanguage = when (manga.url.substringAfter('/').substringBefore('/')) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        author = owner?.username
        initialized = true
    }

    fun toSChapterList(encodedPath: String): List<SChapter> = chapters.map { it.toSChapter(encodedPath) }.sortedByDescending { it.chapterNumber }
}

@Serializable
class OwnerDto(
    val username: String? = null,
)

@Serializable
class ChapterDto(
    private val number: Float,
    private val chapterTitle: String? = null,
    private val createdAt: String? = null,
) {
    fun toSChapter(encodedPath: String) = SChapter.create().apply {
        val numStr = this@ChapterDto.number.toString().removeSuffix(".0")
        url = "$encodedPath/$numStr"
        name = chapterTitle?.takeIf { it.isNotBlank() && it != $$"$undefined" }
            ?: "Bölüm $numStr"
        chapterNumber = this@ChapterDto.number
        dateUpload = Instant.tryParse(createdAt?.removePrefix($$"$D"))
    }
}

@Serializable
class ChapterDataDto(
    private val images: List<ImageDto>,
) {
    fun toPageList(baseUrl: String): List<Page> = images.mapIndexed { i, img ->
        val imgUrl = if (img.url.startsWith("http")) img.url else baseUrl + img.url
        Page(i, imageUrl = imgUrl)
    }
}

@Serializable
class ImageDto(
    val url: String,
)

@Serializable
class PaginationDto(
    val currentPage: Int,
    val totalPages: Int,
) {
    val hasNextPage get() = currentPage < totalPages
}
