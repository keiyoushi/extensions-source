package eu.kanade.tachiyomi.extension.all.palscans

import keiyoushi.source.model.SChapter
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class ChapterListDto(
    private val language: String,
    private val seriesSlug: String,
    private val chapters: List<ChapterDto>,
) {
    // The site lists another language when the series has no chapters in the requested one
    fun toSChapters(lang: String, chapterLabel: String): List<SChapter> = if (language == lang) {
        chapters.filter { it.canRead }.map { it.toSChapter(seriesSlug, chapterLabel) }
    } else {
        emptyList()
    }
}

@Serializable
class ChapterDto(
    private val number: Double,
    private val title: String?,
    private val publishedAt: Instant?,
    val canRead: Boolean,
    private val groups: List<GroupDto>,
) {
    fun toSChapter(seriesSlug: String, chapterLabel: String): SChapter {
        val chapterNumber = number.toString().removeSuffix(".0")
        return SChapter(
            url = "$seriesSlug/chapter-$chapterNumber",
            name = listOfNotNull("$chapterLabel $chapterNumber", title).joinToString(": "),
            number = number,
            scanlators = groups.map { it.name },
            dateUpload = publishedAt?.toEpochMilliseconds() ?: 0L,
        )
    }
}

@Serializable
class GroupDto(
    val name: String,
)

@Serializable
class ReaderDto(
    val pages: List<PageDto>,
)

@Serializable
class PageDto(
    val url: String,
)
