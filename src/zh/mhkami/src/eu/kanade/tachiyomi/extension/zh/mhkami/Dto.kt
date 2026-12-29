package eu.kanade.tachiyomi.extension.zh.mhkami

import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.Serializable
import org.jsoup.parser.Parser

@Serializable
class MangaList(
    val end: Int = 1,
    val data: List<Manga> = emptyList(),
)

@Serializable
class Manga(
    private val id: Int,
    private val name: String,
    private val author: String,
    private val state: String,
    private val cover: String,
    private val content: String,
    private val tags: List<String>,
) {
    fun toSManga() = SManga(
        url = id.toString(),
        title = Parser.unescapeEntities(name, false).cleanTitle(),
        thumbnailUrl = cover,
        author = author.cleanAuthor(),
        status = when (state) {
            "1" -> SManga.Status.COMPLETED
            "0" -> SManga.Status.ONGOING
            else -> SManga.Status.UNKNOWN
        },
        description = content.cleanDescription(),
        genres = tags.map(String::trim),
        readingMode = tags.readingMode(),
    )
}

@Serializable
class ImageList(private val data: Data) {
    val urls get() = data.pic.map { it.pic }

    @Serializable
    class Data(val pic: List<Image>)

    @Serializable
    class Image(val pic: String)
}

// Series copied from another site have a tilde after their title
fun String.cleanTitle() = removeSuffix("~")

fun String.cleanAuthor() = takeIf { it != "N/A" }?.replace(AUTHOR_SEPARATOR, ", ")

fun String.cleanDescription() = MarkdownDescription.Builder()
    .description(
        Parser.unescapeEntities(this, false)
            .substringAfter("的高人气漫画，漫画简介：")
            .replace("\\", ""),
    )
    .build()

fun List<String>.readingMode() = if ("长条" in this) SManga.ReadingMode.LongStrip else null

private val AUTHOR_SEPARATOR = Regex("""\\,|\|""")
