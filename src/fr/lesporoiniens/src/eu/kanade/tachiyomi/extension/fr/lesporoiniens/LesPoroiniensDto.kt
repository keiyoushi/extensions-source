package eu.kanade.tachiyomi.extension.fr.lesporoiniens

import keiyoushi.source.model.SManga
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.longOrNull

object SafeLongDeserializer : KSerializer<Long> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("SafeLong", PrimitiveKind.LONG)

    override fun serialize(encoder: Encoder, value: Long) {
        encoder.encodeLong(value)
    }

    override fun deserialize(decoder: Decoder): Long {
        val jsonDecoder = decoder as? JsonDecoder ?: return try {
            decoder.decodeLong()
        } catch (_: Exception) {
            0L
        }

        return try {
            val element = jsonDecoder.decodeJsonElement()
            when (element) {
                is JsonPrimitive -> {
                    element.longOrNull ?: element.content.toLongOrNull() ?: 0L
                }

                else -> 0L
            }
        } catch (_: Exception) {
            0L
        }
    }
}

@Serializable
class ConfigResponse(
    @SerialName("LOCAL_SERIES_FILES")
    val localSeriesFiles: List<String>,
)

@Serializable
class SeriesData(
    val title: String,
    val description: String?,
    val artist: String?,
    val author: String?,
    val cover: String?,
    val tags: List<String>?,
    @SerialName("release_status")
    val releaseStatus: String?,
    @SerialName("alternative_titles")
    val alternativeTitles: List<String>?,
    @Serializable(with = ChaptersAsMapSerializer::class)
    val chapters: Map<String, ChapterData>?,
)

@Serializable
class ChapterData(
    val title: String?,
    val volume: String?,
    @SerialName("last_updated")
    @Serializable(with = SafeLongDeserializer::class)
    val lastUpdated: Long = 0L,
    val licencied: Boolean = false,
    val groups: Map<String, String>?,
)

@Serializable
class LocalReaderData(
    val series: LocalSeriesData,
)

@Serializable
class LocalSeriesData(
    @Serializable(with = ChaptersAsMapSerializer::class)
    val chapters: Map<String, ChapterData>? = null,
)

object ChaptersAsMapSerializer : JsonTransformingSerializer<Map<String, ChapterData>>(
    MapSerializer(String.serializer(), ChapterData.serializer()),
) {
    override fun transformDeserialize(element: JsonElement): JsonElement {
        if (element is JsonArray) {
            return JsonObject(
                element.mapIndexed { index, item ->
                    (index + 1).toString() to item
                }.toMap(),
            )
        }
        return element
    }
}

@Serializable
class PageData(
    val link: String,
)

val SeriesData.mangaUrl: String
    get() = "/${toSlug(title)}"

fun SeriesData.toSManga(): SManga = SManga.create().apply {
    title = this@toSManga.title
    artist = this@toSManga.artist
    author = this@toSManga.author
    thumbnailUrl = this@toSManga.cover
    url = this@toSManga.mangaUrl
}

fun SeriesData.toDetailedSManga(): SManga = toSManga().apply {
    val baseDescription = this@toDetailedSManga.description.let {
        if (it?.contains("Pas de synopsis", ignoreCase = true) == true) null else it
    }

    val altTitles = this@toDetailedSManga.alternativeTitles
    description = if (!altTitles.isNullOrEmpty()) {
        buildString {
            if (!baseDescription.isNullOrBlank()) {
                append(baseDescription)
                append("\n\n")
            }
            append("Alternative Titles:\n")
            append(altTitles.joinToString("\n") { "• $it" })
        }
    } else {
        baseDescription
    }

    genre = this@toDetailedSManga.tags?.joinToString().orEmpty()
    status = when (this@toDetailedSManga.releaseStatus) {
        "En cours" -> SManga.Status.ONGOING
        "Finis", "Fini" -> SManga.Status.COMPLETED
        else -> SManga.Status.UNKNOWN
    }
}

private val accentsMap = mapOf(
    'à' to 'a', 'á' to 'a', 'â' to 'a', 'ä' to 'a', 'ã' to 'a',
    'è' to 'e', 'é' to 'e', 'ê' to 'e', 'ë' to 'e',
    'ì' to 'i', 'í' to 'i', 'î' to 'i', 'ï' to 'i',
    'ò' to 'o', 'ó' to 'o', 'ô' to 'o', 'ö' to 'o', 'õ' to 'o',
    'ù' to 'u', 'ú' to 'u', 'û' to 'u', 'ü' to 'u',
    'ç' to 'c', 'ñ' to 'n',
)

private val nonSlugChars = Regex("[^a-z0-9\\s-]")
private val whitespace = Regex("\\s")

fun toSlug(input: String?, slugSeparator: String = "-"): String {
    if (input == null) return ""

    return input
        .lowercase()
        .map { accentsMap[it] ?: it }
        .joinToString("")
        .replace(nonSlugChars, "")
        .replace(whitespace, slugSeparator)
}
