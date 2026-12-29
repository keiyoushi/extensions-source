package eu.kanade.tachiyomi.extension.th.kurotoon

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.int
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Instant

/** A SvelteKit page's data: [toJson] rebuilds the usual JSON from the list of its values. */
@Serializable
class SvelteData(
    private val nodes: List<SvelteNode?>,
) {
    fun toJson(): JsonElement {
        // The first nodes are the site's layout. A missing page is answered with 200 and an error node.
        val node = nodes.last()!!
        val values = node.data ?: error(node.error!!.message)
        return values.valueAt(0)
    }

    // Objects and lists hold the positions of their values, a date is ["Date", "2026-12-24T..."]
    private fun JsonArray.valueAt(position: Int): JsonElement = when (val value = this[position]) {
        is JsonObject -> JsonObject(value.mapValues { valueAt(it.value.int) })
        is JsonArray -> if ((value.firstOrNull() as? JsonPrimitive)?.isString == true) value[1] else JsonArray(value.map { valueAt(it.int) })
        is JsonPrimitive -> value
    }
}

@Serializable
class SvelteNode(
    val data: JsonArray?,
    val error: SvelteError?,
)

@Serializable
class SvelteError(
    val message: String,
)

@Serializable
class SearchPage(
    val searchResults: List<Comic>,
    val pagination: Pagination,
    val filterOptions: FilterOptions,
)

@Serializable
class Pagination(
    val hasNext: Boolean,
)

@Serializable
class FilterOptions(
    val genres: List<GenreOption>,
)

@Serializable
class GenreOption(
    val value: String,
    val label: String,
    val count: Int,
)

@Serializable
class ComicPage(
    val comic: Comic,
    val recommendedComics: List<Comic>,
)

@Serializable
class Comic(
    val slug: String,
    private val title: String,
    private val coverUrl: String?,
    private val description: String?,
    private val status: String,
    private val type: String,
    private val genres: List<Genre>?,
    private val views: Long?,
) {
    fun toSManga(): SManga {
        val genres = genres.orEmpty().map { it.name }
        return SManga(
            url = slug,
            title = title.trim(),
            thumbnailUrl = coverUrl,
            status = when (status) {
                "Ongoing" -> SManga.Status.ONGOING
                "Completed" -> SManga.Status.COMPLETED
                "Hiatus" -> SManga.Status.ON_HIATUS
                "Cancelled" -> SManga.Status.CANCELLED
                else -> SManga.Status.UNKNOWN
            },
            // Most series of the type Manga are Korean, which only their genres tell
            originalLanguage = when {
                "มังงะเกาหลี" in genres -> "ko"
                "มังงะจีน" in genres -> "zh"
                "มังงะญี่ปุ่น" in genres -> "ja"
                type == "Manhwa" -> "ko"
                type == "Manhua" -> "zh"
                else -> null
            },
            description = MarkdownDescription.Builder().description(description.takeUnless { it in EMPTY_DESCRIPTIONS }).build(),
            genres = genres + type,
            stats = SManga.Stats(views = views),
        )
    }
}

@Serializable
class Genre(
    val name: String,
)

@Serializable
class ChapterList(
    val chapters: List<Chapter>,
)

@Serializable
class Chapter(
    private val slug: String,
    private val number: String,
    private val title: String?,
    private val createdAt: String,
) {
    fun toSChapter(): SChapter {
        val number = number.toDouble()
        return SChapter(
            url = slug,
            name = listOfNotNull("ตอนที่ ${number.toString().removeSuffix(".0")}", title).joinToString(" "),
            number = number,
            dateUpload = Instant.tryParse(createdAt),
        )
    }
}

@Serializable
class ReaderPage(
    val chapter: ChapterImages,
    val comic: Comic,
)

@Serializable
class ChapterImages(
    val images: List<String>,
)

// "No synopsis yet" and "no description"
private val EMPTY_DESCRIPTIONS = setOf("ยังไม่มีเรื่องย่อในตอนนี้", "ไม่มีคำอธิบาย")
