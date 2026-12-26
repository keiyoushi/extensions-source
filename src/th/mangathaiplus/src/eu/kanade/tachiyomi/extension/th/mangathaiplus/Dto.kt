package eu.kanade.tachiyomi.extension.th.mangathaiplus

import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class IndexDto(@SerialName("docs") val mangas: List<MangaDto>)

@Serializable
class MangaDto(
    private val slug: String,
    private val title: String,
    private val altTitles: List<String>,
    private val cover: String,
    val type: String,
    val isColored: Boolean,
    val status: String,
    val genres: List<String>,
) {
    fun matches(words: List<String>) = (altTitles + title).any { title ->
        words.all { title.contains(it, ignoreCase = true) }
    }

    fun toSManga(imageUrl: String) = SManga(
        url = slug,
        title = title,
        // Some covers come with the address of the bucket behind the image host
        thumbnailUrl = "$imageUrl/${cover.substringAfter(".r2.dev/")}-480.jpg",
    )
}

@Serializable
class ImageDto(val src: String)

@Serializable
class GenreDto(val name: String, val slug: String)
