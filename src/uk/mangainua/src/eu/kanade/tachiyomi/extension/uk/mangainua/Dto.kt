package eu.kanade.tachiyomi.extension.uk.mangainua

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl

@Serializable
class SearchWrapper(
    val pages: Int? = 1,
    val items: List<SearchManga>,
)

@Serializable
class SearchManga(
    private val id: Int,
    private val name: String,
    private val img: String,
    private val url: String,
) {
    fun toSManga(baseUrl: String): SManga? {
        // If there is no img, it's (probably) deleted manga, but site still shows it in search results
        // Example: https://manga.in.ua/mangas/?sort=name
        if (img.isEmpty()) return null

        return SManga.create().apply {
            title = name
            thumbnailUrl = baseUrl.toHttpUrl().resolve(img).toString()
            url = baseUrl.toHttpUrl().resolve(this@SearchManga.url)!!.encodedPath
            memo = buildJsonObject {
                put("id", id.toString())
            }
        }
    }
}

@Serializable
class ChaptersWrapper(
    val chapters: List<Chapter>,
)

@Serializable
class Chapter(
    private val tom: String,
    private val num: String,
    private val name: String,
    private val link: String,
    private val date: Int,
    private val team: String,
) {
    fun toSChapter(baseUrl: String) = SChapter.create().apply {
        url = baseUrl.toHttpUrl().resolve(link)!!.encodedPath
        scanlators = listOfNotNull(team.takeIf(String::isNotEmpty))
        dateUpload = date.times(1000L)
        volume = tom.toIntOrNull()
        number = num.toDoubleOrNull() ?: Double.NaN
        name = buildString {
            append("Том $tom Розділ $num")
            this@Chapter.name.takeIf(String::isNotEmpty)?.let { append(" $it") }
        }
    }
}

@Serializable
class GenreList(
    val genres: List<Genres>,
)

@Serializable
class Genres(
    val id: Int,
    val name: String,
)
