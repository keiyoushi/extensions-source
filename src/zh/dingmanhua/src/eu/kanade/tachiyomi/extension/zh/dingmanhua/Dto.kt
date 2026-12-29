package eu.kanade.tachiyomi.extension.zh.dingmanhua

import keiyoushi.source.model.SChapter
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.Serializable
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class ChapterListDto(private val data: DataDto) {
    fun toSChapters() = data.chapters.orEmpty().map { it.toSChapter() }

    @Serializable
    class DataDto(val chapters: List<ChapterDto>?)
}

@Serializable
class ChapterDto(
    private val id: Int,
    private val contentId: Int,
    private val chapterName: String,
    private val createdAt: String,
) {
    fun toSChapter() = SChapter(
        url = "$contentId-$id",
        name = chapterName.trim(),
        dateUpload = DATE_FORMAT.tryParseDateTime(createdAt, ZoneOffset.UTC),
    )
}

private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
