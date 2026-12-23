package eu.kanade.tachiyomi.extension.en.bakaloli

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.string
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl

@Serializable
class ListRequestDto(
    private val action: String,
    private val items: ListItemsDto,
)

@Serializable
class ListItemsDto(
    private val href: String,
    private val what: Int,
)

@Serializable
class ListDto(
    val items: List<ItemDto>,
)

@Serializable
class ItemDto(
    val href: String,
    val lastModified: Long,
    private val time: Long,
    private val thumbSquare: String?,
    private val tags: TagsDto?,
) {
    val isFolder get() = href.endsWith("/")

    fun name(baseUrl: String) = (baseUrl + href).toHttpUrl().pathSegments.last { it.isNotEmpty() }

    fun number(baseUrl: String) = NUMBER_REGEX.find(name(baseUrl))?.value?.toDouble()

    fun toSManga(baseUrl: String) = SManga(
        url = href,
        title = name(baseUrl),
        thumbnailUrl = thumbSquare?.let { baseUrl + it },
        author = tags?.author?.names(),
        artist = tags?.artist?.names(),
        genres = listOfNotNull(tags?.type),
        description = MarkdownDescription.Builder().description(tags?.description).build(),
        status = when (tags?.status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        },
    )

    fun toSChapter(baseUrl: String) = SChapter(
        url = href,
        name = name(baseUrl),
        number = number(baseUrl) ?: Double.NaN,
        dateUpload = time,
    )

    // Authors are either one name or a list of them
    private fun JsonElement.names() = (this as? JsonArray)?.joinToString { it.string } ?: string

    companion object {
        private val NUMBER_REGEX = Regex("""\d+(?:\.\d+)?""")
    }
}

@Serializable
class TagsDto(
    val type: String?,
    val author: JsonElement?,
    val artist: JsonElement?,
    val status: String?,
    val description: String?,
)
