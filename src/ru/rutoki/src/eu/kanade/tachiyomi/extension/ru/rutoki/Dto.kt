package eu.kanade.tachiyomi.extension.ru.rutoki

import keiyoushi.source.model.SManga
import keiyoushi.utils.string
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray

@Serializable
class SearchResponse(
    @SerialName("i") val items: List<SearchItem>,
)

@Serializable
class SearchItem(
    private val uri: String,
    private val src: String,
    @SerialName("ru") private val title: String,
) {
    fun toSManga() = SManga(
        url = uri.substringAfterLast('/'),
        title = title,
        thumbnailUrl = src,
    )
}

@Serializable
class LatestResponse(
    @SerialName("i") val items: List<LatestItem>,
)

@Serializable
class LatestItem(
    private val uri: String,
    @SerialName("poster_uri") private val posterUri: String,
    @SerialName("names_ru") private val title: String,
    private val genres: List<JsonArray>,
) {
    fun toSManga() = SManga(
        url = uri,
        title = title,
        thumbnailUrl = posterUri,
        genre = genres.joinToString { it[1].string }.ifEmpty { null },
    )
}

/** A search panel genre chip; [index] is its bit in the search request */
@Serializable
class GenreDto(val index: Int, val name: String)

@Serializable
class ReaderResponse(
    @SerialName("i") val imageBase: String,
    @SerialName("j") val pages: String,
)

@Serializable
class ReaderPage(
    @SerialName("i") val textAreas: List<TextArea>,
)

@Serializable
class TextArea(
    @SerialName("p") val bounds: List<Int>,
    @SerialName("c") val blocks: List<TextBlock>,
)

@Serializable
class TextBlock(
    @SerialName("s") val fontSize: Float,
    @SerialName("a") val angle: Float = 0f,
    @SerialName("r") val color: String?,
    @SerialName("l") val lines: List<TextLine>,
)

@Serializable
class TextLine(
    @SerialName("x") val position: List<Float>,
    @SerialName("t") val text: String,
)
