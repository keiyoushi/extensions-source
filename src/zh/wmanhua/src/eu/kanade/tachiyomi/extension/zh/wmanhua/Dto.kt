package eu.kanade.tachiyomi.extension.zh.wmanhua

import keiyoushi.source.model.SChapter
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

const val MANGA_ID = "mangaId"

private val NUMBER_REGEX = Regex("""第(\d+(?:\.\d+)?)(?:-\d+)?[话話回]""")
private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

@Serializable
class ChaptersDto(
    private val data: DataDto,
) {
    fun toSChapterList() = data.chapters.orEmpty().asReversed().map { it.toSChapter() }
}

@Serializable
class DataDto(
    val chapters: List<ChapterDto>?,
)

@Serializable
class ChapterDto(
    private val id: Int,
    private val contentId: Int,
    private val chapterName: String,
    private val createdAt: String,
) {
    fun toSChapter() = SChapter(
        url = id.toString(),
        name = chapterName,
        // Mihon reads "第3季 第31话" as chapter 3
        number = NUMBER_REGEX.find(chapterName)?.let { it.groupValues[1].toDouble() } ?: Double.NaN,
        dateUpload = DATE_FORMAT.tryParseDateTime(createdAt, ZoneOffset.UTC),
        memo = buildJsonObject { put(MANGA_ID, contentId) },
    )
}

@Serializable
class TagDto(
    val name: String,
    val id: String,
)
