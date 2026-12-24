package eu.kanade.tachiyomi.multisrc.qwikkomik

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.getObject
import keiyoushi.utils.obj
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import org.jsoup.parser.Parser
import kotlin.time.Instant

@Serializable
class QwikDataDto(
    @SerialName("_entry") private val entry: String,
    @SerialName("_objs") private val objects: List<JsonElement>,
) {
    /** What the page's loaders returned. Their names are hashes that change when the site is rebuilt. */
    fun loaderResults(): Collection<JsonElement> = resolve(entry).obj.getObject("loaders").values

    // Members and items are base 36 indexes into the objects; "\u0001" is undefined and "\u0006" starts a date
    private fun resolve(index: String): JsonElement = when (val value = objects[index.toInt(36)]) {
        is JsonObject -> JsonObject(value.mapValues { resolve(it.value.string) })
        is JsonArray -> JsonArray(value.map { resolve(it.string) })
        is JsonPrimitive -> when {
            !value.isString -> value
            value.content == "\u0001" -> JsonNull
            else -> JsonPrimitive(value.content.removePrefix("\u0006"))
        }
    }
}

@Serializable
class SeriesPageDto(
    val items: List<SeriesDto>,
    val totalPages: Int,
)

@Serializable
class SeriesDto(
    val slug: String,
    val type: String,
    private val title: String,
    private val status: String,
    private val alter: String?,
    private val synopsis: String?,
    private val poster: String?,
    private val counter: Long?,
    @SerialName("is_adult") private val isAdult: Boolean = false,
    @SerialName("taxonomy_relation") private val taxonomies: List<TaxonomyRelationDto> = emptyList(),
    private val chapters: List<ChapterDto> = emptyList(),
) {
    fun toSManga(url: String, imageProxy: String) = SManga(
        url = url,
        title = title.unescapeEntities(),
        altTitles = altTitles(),
        thumbnailUrl = poster?.takeIf { it.startsWith("http") }?.substringBefore('?')?.proxied(imageProxy),
        artist = names("artist").joinToString().ifEmpty { null },
        author = names("author").joinToString().ifEmpty { null },
        status = when (status.lowercase()) {
            "on-going", "ongoing" -> SManga.Status.ONGOING
            "end", "completed" -> SManga.Status.COMPLETED
            "hiatus", "on-hold" -> SManga.Status.ON_HIATUS
            "canceled" -> SManga.Status.CANCELLED
            "upcoming" -> SManga.Status.UPCOMING
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = when (type) {
            "Manga" -> "ja"
            "Manhwa" -> "ko"
            "Manhua" -> "zh"
            else -> null
        },
        contentRating = if (isAdult) SManga.ContentRating.Adults else null,
        description = MarkdownDescription.Builder()
            .description(synopsis?.unescapeEntities()?.replace(INDENTATION, " ")?.takeIf { it.any(Char::isLetterOrDigit) })
            .build(),
        genres = (listOf(type) + names("genre")).distinct(),
        stats = SManga.Stats(views = counter),
    )

    private fun altTitles(): List<String> {
        val names = alter?.unescapeEntities() ?: return emptyList()
        return (names.split(TITLE_SEPARATOR).takeIf { it.size > 1 } ?: names.split(", ")).filter { it.any(Char::isLetterOrDigit) }
    }

    private fun names(type: String) = taxonomies.map { it.taxonomy }.filter { it.type == type && it.name != "Unknown" }.map { it.name }

    /** Newest chapters of a series of the home page, to keep with it. */
    fun newestChapters(): JsonObject = buildJsonObject {
        if (chapters.isNotEmpty()) put(NEWEST_CHAPTERS, chapters.toJsonElement())
    }

    fun toSChapters(manga: SManga): List<SChapter> {
        val newest = manga.memo[NEWEST_CHAPTERS]?.parseAs<List<ChapterDto>>().orEmpty()
        return (chapters + newest).distinctBy { it.number }.sortedByDescending { it.number }.map { it.toSChapter(manga.url) }
    }

    companion object {
        private const val NEWEST_CHAPTERS = "chapters"
        private val INDENTATION = Regex("""\n? {2,}""")
        private val TITLE_SEPARATOR = Regex(""" *; *| [|/•] """)
    }
}

@Serializable
class TaxonomyRelationDto(val taxonomy: TaxonomyDto)

@Serializable
class TaxonomyDto(val name: String, val type: String)

@Serializable
class ChapterDto(
    private val chapter: JsonPrimitive,
    @SerialName("created_at") private val createdAt: String?,
) {
    val number get() = chapter.double

    fun toSChapter(mangaUrl: String) = SChapter(
        url = "$mangaUrl/chapter-${chapter.content}",
        name = "Chapter ${chapter.content}",
        number = number,
        dateUpload = Instant.tryParse(createdAt),
    )
}

private fun String.unescapeEntities() = Parser.unescapeEntities(this, false)

/** Address of an image as the site loads it: through its [proxy], unless it is on one of its own hosts. */
fun String.proxied(proxy: String): String {
    val url = replaceFirst("http://", "https://")
    return if ("imgkomik.xyz" in url || "manhwature.com" in url) url else "$proxy/${url.substringAfter("://")}"
}
