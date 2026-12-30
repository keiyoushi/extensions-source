package eu.kanade.tachiyomi.multisrc.mangataro

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.toJsonString
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.parser.Parser
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

@Serializable
class SearchPayload(
    private val page: Int,
    private val search: String,
    @Serializable(with = StringifiedListSerializer::class)
    private val years: List<Int>,
    @Serializable(with = StringifiedListSerializer::class)
    private val genres: List<Int>,
    @Serializable(with = StringifiedListSerializer::class)
    private val types: List<String>,
    @Serializable(with = StringifiedListSerializer::class)
    private val statuses: List<String>,
    private val sort: String,
    private val genreMatchMode: String,
)

class StringifiedListSerializer<T>(elementSerializer: KSerializer<T>) : JsonTransformingSerializer<List<T>>(ListSerializer(elementSerializer)) {

    override fun transformSerialize(element: JsonElement) = JsonPrimitive(element.toJsonString())
}

@Serializable
class SearchQueryPayload(
    private val limit: Int,
    private val query: String,
)

@Serializable
class SearchQueryResponse(
    val results: List<SearchManga>,
)

@Serializable
class SearchManga(
    val id: Int,
    private val slug: String,
    private val title: String,
    private val thumbnail: String,
    val type: String,
    private val description: String,
    private val status: String,
) {
    fun toSManga() = SManga(
        url = MangaUrl(id.toString(), slug).toJsonString(),
        title = title.unescapeHtml(),
        thumbnailUrl = thumbnail,
        status = status.toStatus(),
        description = description.toDescription(),
    )
}

@Serializable
class BrowseManga(
    private val id: String,
    private val url: String,
    private val title: String,
    private val cover: String,
    private val type: String,
    private val description: String,
    private val status: String,
) {
    /** `null` for a novel, and for an entry without a page of its own (blank url, unpublished title). */
    fun toSMangaOrNull(): SManga? {
        val slug = url.toHttpUrlOrNull()?.mangaSlug()
        if (type == "Novel" || slug == null) return null

        return SManga(
            url = MangaUrl(id, slug).toJsonString(),
            title = title.unescapeHtml(),
            thumbnailUrl = cover,
            status = status.toStatus(),
            description = description.toDescription(),
        )
    }
}

@Serializable
class MangaTitle(
    private val id: Int,
    private val slug: String,
    private val title: Rendered,
    @SerialName("_embedded")
    private val embedded: Embedded?,
) {
    fun toSManga() = SManga(
        url = MangaUrl(id.toString(), slug).toJsonString(),
        title = title.rendered.unescapeHtml(),
        thumbnailUrl = embedded?.covers?.firstOrNull()?.url,
    )
}

@Serializable
class Rendered(
    val rendered: String,
)

@Serializable
class Embedded(
    @SerialName("wp:featuredmedia")
    val covers: List<Cover>,
)

@Serializable
class Cover(
    @SerialName("source_url")
    val url: String?,
)

@Serializable
class MangaUrl(
    val id: String,
    val slug: String,
)

@Serializable
class ChapterList(
    val chapters: List<Chapter>,
    @SerialName("has_more")
    val hasMore: Boolean = false,
)

@Serializable
class Chapter(
    // false for a deleted chapter
    private val url: JsonPrimitive,
    private val chapter: String,
    private val title: String,
    private val date: String,
    private val likes: String,
    @SerialName("chapter_type")
    private val type: String,
    @SerialName("group_name")
    private val groupName: String?,
    val language: String,
) {
    val isReadable get() = url.isString && type == "media"

    fun toSChapter() = SChapter(
        url = getUrlWithoutDomain(url.content.removeSuffix("/")),
        name = buildString {
            append("Chapter ", chapter)
            title.unlessPlaceholder()?.let { append(": ", it.unescapeHtml().trim()) }
        },
        number = chapter.toDoubleOrNull() ?: Double.NaN,
        scanlators = listOfNotNull(groupName?.unlessPlaceholder()),
        dateUpload = date.parseRelativeDate(),
        stats = SChapter.Stats(likes = likes.toLongOrNull()),
    )

    private fun String.unlessPlaceholder() = takeIf { it.isNotBlank() && it != "N/A" && it != "—" }
}

@Serializable
class Pages(
    val images: List<String>,
)

@Serializable
class FilterData(
    val years: List<Int>,
    val statuses: List<String>,
    val tags: List<Tag>,
)

@Serializable
class Tag(
    val name: String,
    val id: Int,
)

internal fun String?.toStatus() = when (this) {
    "Ongoing" -> SManga.Status.ONGOING
    "Completed" -> SManga.Status.COMPLETED
    "Hiatus" -> SManga.Status.ON_HIATUS
    "Cancelled" -> SManga.Status.CANCELLED
    else -> SManga.Status.UNKNOWN
}

private fun String.toDescription() = MarkdownDescription.Builder().description(unescapeHtml()).build()

private val relativeDateRegex = Regex("""(\d+) (second|minute|hour|day|week|month|year)s? ago""")

private fun String.parseRelativeDate(): Long {
    val (amount, unit) = relativeDateRegex.matchEntire(this)?.destructured ?: return 0L
    return ZonedDateTime.now()
        .minus(amount.toLong(), ChronoUnit.valueOf("${unit.uppercase()}S"))
        .toInstant()
        .toEpochMilli()
}

fun String.unescapeHtml(): String {
    var decoded = this
    do {
        val previous = decoded
        decoded = Parser.unescapeEntities(decoded, false)
    } while (decoded != previous)
    return decoded
}
