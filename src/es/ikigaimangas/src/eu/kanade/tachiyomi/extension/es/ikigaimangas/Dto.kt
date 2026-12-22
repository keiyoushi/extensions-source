package eu.kanade.tachiyomi.extension.es.ikigaimangas

import keiyoushi.source.model.SManga
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl

@Serializable
class QwikData(
    @SerialName("_objs") val objects: List<JsonElement>,
) {
    inline fun <reified T> parseAsList(): List<T> = objects.filterIsInstance<JsonObject>()
        .map { entry -> JsonObject(entry.mapValues { resolve(it.value) }).parseAs<T>() }

    // References are base-36 indexes into _objs
    fun resolve(reference: JsonElement): JsonElement = when (val value = objects.getOrNull(reference.string.toInt(radix = 36))) {
        null -> JsonNull
        is JsonArray -> JsonArray(value.map(::resolve))
        else -> value
    }
}

@Serializable
class QwikSeriesDto(
    private val name: String,
    @SerialName("other_names") private val otherNames: List<String>?,
    private val slug: String,
    private val cover: String?,
    val type: String?,
    @SerialName("is_mature") val isMature: Boolean = false,
) {
    val titles get() = listOf(name) + otherNames.orEmpty()

    fun toSManga(coverBaseUrl: HttpUrl) = SManga(
        url = slug,
        title = name,
        thumbnailUrl = cover?.let { coverBaseUrl.resolve(it)?.toString() },
    )
}

class SeriesCatalogue(
    val series: List<QwikSeriesDto>,
    val coverBaseUrl: HttpUrl,
)

@Serializable
class PagesDto(
    val pages: List<String>?,
)
