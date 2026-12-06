package eu.kanade.tachiyomi.extension.zh.mhkami

import keiyoushi.source.model.SManga
import kotlinx.serialization.Serializable
import org.jsoup.parser.Parser

@Serializable
class MangaList(
    val end: Int = 1,
    val data: List<Manga>,
)

@Serializable
class Manga(
    val id: Int,
    val name: String,
    val author: String,
    val state: String,
    val cover: String,
    val content: String,
    val tags: List<String>,
) {
    fun toSManga() = SManga.create().apply {
        url = id.toString()
        title = name
        author = this@Manga.author.replace("\\,", ", ")
        description = Parser.unescapeEntities(content, false)
        genre = tags.joinToString()
        status = when (state) {
            "1" -> SManga.Status.COMPLETED
            "0" -> SManga.Status.ONGOING
            else -> SManga.Status.UNKNOWN
        }
        thumbnailUrl = cover
    }
}
