package eu.kanade.tachiyomi.extension.ko.toptoon

import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.parseAs
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.jsoup.parser.Parser

@Serializable
class MangaDto(
    val id: String,
    val meta: MetaDto,
    val lastUpdated: LastUpdatedDto,
    private val tag: List<NameDto>,
    private val keyword: List<KeywordDto>,
    private val comicWeekly: List<WeeklyDto>,
    private val thumbnail: ThumbnailDto,
) {
    val isAdult get() = meta.adult == 1
    val isCompleted get() = "complete" in meta.type
    val genres get() = meta.genre.map { it.name }

    // Completed series keep the day they had, and other lists have the higher numbers
    val days get() = if (isCompleted) emptyList() else comicWeekly.map { it.list }.sorted().mapNotNull { DAYS.getOrNull(it - 1) }

    private val authorList get() = (meta.authorList as? JsonObject)?.parseAs<AuthorsDto>() ?: AuthorsDto()
    val authors get() = authorList.run { writers + painters }.distinct()

    fun matches(query: String): Boolean {
        val text = query.withoutSpaces()
        return (authors + meta.title + tag.map { it.name } + keyword.map { it.name }).any { it.withoutSpaces().contains(text, ignoreCase = true) }
    }

    fun toSManga() = SManga(
        url = id,
        title = meta.title.trim(),
        thumbnailUrl = thumbnail.portrait,
        banner = thumbnail.wide,
        author = authorList.run { writers.ifEmpty { painters } }.joinToString(),
        artist = authorList.painters.joinToString(),
        status = if (isCompleted) SManga.Status.COMPLETED else SManga.Status.ONGOING,
        rating = SManga.Rating.of(meta.rating.takeIf { it > 0 }, 10),
        description = MarkdownDescription.Builder().description(meta.text).build(),
        genres = (genres + tag.map { it.name }).distinct(),
        extraInfo = listOf(SManga.ExtraInfo("연재", days)),
        stats = SManga.Stats(views = meta.viewCount),
        readingMode = SManga.ReadingMode.LongStrip,
    )
}

@Serializable
class MetaDto(
    val title: String,
    val adult: Int,
    val type: List<String>,
    val genre: List<NameDto>,
    val rating: Double,
    val viewCount: Long,
    val weeklyViewCount: Long,
    @SerialName("date_open") val openedAt: String,
    // An empty array when there is no author
    val authorList: JsonElement,
    private val description: String,
) {
    // Plain text but for its line breaks: titles are quoted <like this>
    val text get() = Parser.unescapeEntities(description.replace(LINE_BREAK, "\n"), false)

    companion object {
        private val LINE_BREAK = Regex("""<br>\s*""")
    }
}

@Serializable
class AuthorsDto(
    private val originData: List<NameDto> = emptyList(),
    private val writerData: List<NameDto> = emptyList(),
    private val painterData: List<NameDto> = emptyList(),
) {
    val writers get() = (originData + writerData).map { it.name }.distinct()
    val painters get() = painterData.map { it.name }
}

@Serializable
class NameDto(val name: String)

@Serializable
class KeywordDto(@SerialName("keywordName") val name: String)

@Serializable
class WeeklyDto(@SerialName("comic_weekly") val list: Int)

@Serializable
class LastUpdatedDto(val publishedAt: String)

@Serializable
class ThumbnailDto(val portrait: String, val wide: String)

val DAYS = arrayOf("월", "화", "수", "목", "금", "토", "일")

private fun String.withoutSpaces() = filterNot { it.isWhitespace() }
