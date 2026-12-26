package eu.kanade.tachiyomi.extension.zh.renta

import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import org.jsoup.nodes.Document

/** Props of every Astro island rendering [component]. */
fun Document.islands(component: String): List<JsonElement> = select("astro-island[component-url*=/$component.]")
    .map { JsonObject(it.attr("props").parseAs<JsonObject>().mapValues { (_, prop) -> prop.unwrapProp() }) }

// Astro serializes a prop as [type, value], where type 1 is an array of props, and undefined as [type]
private fun JsonElement.unwrapProp(): JsonElement {
    val value = (this as JsonArray).getOrNull(1)
    return when (value) {
        null -> JsonNull
        is JsonArray -> JsonArray(value.map { it.unwrapProp() })
        is JsonObject -> JsonObject(value.mapValues { it.value.unwrapProp() })
        else -> value
    }
}
