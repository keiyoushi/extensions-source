package eu.kanade.tachiyomi.extension.tr.yaoiflix

import keiyoushi.source.model.SChapter
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class SeriesDto(
    val image: String?,
    val description: String?,
    val genre: List<String>,
)

@Serializable
class ChapterListDto(
    private val mangaSlug: String,
    private val chapters: List<ChapterDto>,
) {
    fun toSChapterList() = chapters.reversed().map { it.toSChapter(mangaSlug) }
}

@Serializable
class ChapterDto(
    private val number: Float,
    private val slug: String,
    private val title: String?,
    private val publishedAt: String?,
) {
    fun toSChapter(mangaSlug: String) = SChapter(
        url = "/manga/$mangaSlug/$slug",
        name = buildString {
            append("Bölüm ", number.toString().removeSuffix(".0"))
            if (!title.isNullOrBlank()) append(": ", title)
        },
        chapterNumber = number,
        dateUpload = Instant.tryParse(publishedAt),
    )
}

@Serializable
class ChapterPagesDto(
    private val slug: String,
    val images: List<ImageDto>,
)

@Serializable
class ImageDto(
    val position: Int,
    val url: String,
)
