package eu.kanade.tachiyomi.extension.en.cyrisia

import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.text.Normalizer

class Comic(val rank: Int, val series: SeriesDto, private val metadata: MetadataDto) {
    val genres get() = metadata.genres

    fun hasGenre(name: String) = genres.any { it.equals(name, ignoreCase = true) }

    fun hasStatus(status: String) = metadata.status.equals(status, ignoreCase = true)

    fun matches(query: String): Boolean {
        if (query.isBlank()) return true
        val titles = metadata.altTitles + series.title
        val folded = query.fold()
        return if (folded.isEmpty()) {
            titles.any { query.lowercase() in it.lowercase() }
        } else {
            titles.any { folded in it.fold() }
        }
    }
}

@Serializable
class SeriesDto(
    val name: String,
    val updated: Long,
    val count: Int,
    val views: Long = 0,
    @SerialName("week") val weeklyViews: Long = 0,
    val favorites: Long = 0,
    private val kind: String,
    private val epubs: List<String>,
) {
    val isComic get() = kind == "comic"
    val title get() = name.toTitle()

    fun toSManga(baseUrl: String) = SManga(
        url = name,
        title = title,
        thumbnailUrl = "$baseUrl/api/cover".toHttpUrl().newBuilder()
            .addQueryParameter("series", name)
            .addQueryParameter("v", epubs[0])
            .build().toString(),
    )
}

@Serializable
class MetadataDto(
    val genres: List<String> = emptyList(),
    val synopsis: String?,
    private val aliases: String?,
    // The whole list says "completed" in the first one, a single series "complete" in the second
    @SerialName("status") private val listStatus: String?,
    @SerialName("publication_status") private val seriesStatus: String?,
) {
    val status get() = listStatus ?: seriesStatus
    val altTitles get() = aliases?.split(", ").orEmpty()
    val isLongStrip get() = genres.any { it.lowercase() in LONG_STRIP_GENRES }
    val isLeftOut get() = genres.any { genre -> LEFT_OUT_GENRES.any { genre.startsWith(it, ignoreCase = true) } }

    companion object {
        private val LONG_STRIP_GENRES = setOf("long strip", "webtoon", "webtoons")
        private val LEFT_OUT_GENRES = listOf("loli", "shota")
    }
}

@Serializable
class ChapterListDto(val rows: List<List<String>>)

@Serializable
class PageListDto(val urls: List<String> = emptyList(), val error: String?)

private val SUFFIX_REGEX = Regex(""" \((?:Comic|Manga)\)$""")

// The names of the site tell the comic from the novel
fun String.toTitle() = replace(SUFFIX_REGEX, "")

// "Re:ZERO" is also written "ReZero" and "re zero"
fun String.fold() = Normalizer.normalize(this, Normalizer.Form.NFKD).filter(Char::isLetterOrDigit).lowercase()
