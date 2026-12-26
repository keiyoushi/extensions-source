package eu.kanade.tachiyomi.extension.en.spiderscans

import keiyoushi.source.model.SChapter
import keiyoushi.utils.parseCount
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl

@Serializable
class ChapterDto(
    private val url: String,
    private val number: Double,
    private val title: String,
    private val date: String,
    private val views: String,
) {
    fun toSChapter(parseDate: (String) -> Long) = SChapter(
        url = url.toHttpUrl().pathSegments.joinToString("/", "/"),
        // The title can hold several lines, or no number at all
        name = title.lines().firstOrNull { it.startsWith("Chapter ") } ?: "Chapter ${number.toString().removeSuffix(".0")}: $title",
        number = number,
        dateUpload = parseDate(date),
        stats = SChapter.Stats(views = views.parseCount()),
    )
}
