package eu.kanade.tachiyomi.extension.es.aedex

import eu.kanade.tachiyomi.multisrc.catharsis.ChapterDto
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.nodes.Document

private val FLIGHT_CHUNK = Regex("""self\.__next_f\.push\((\[.*])\)""", RegexOption.DOT_MATCHES_ALL)
private const val CHAPTERS_KEY = "\"capitulos\":["

// The series page carries the real chapter list in its Next.js data; the backend's own
// `capitulos` is filled with decoy chapters for any client.
fun Document.pageChapters(): List<ChapterDto> {
    val data = select("script").joinToString("") { script ->
        FLIGHT_CHUNK.find(script.data())?.groupValues?.get(1)
            ?.let { runCatching { it.parseAs<JsonArray>() }.getOrNull() }
            ?.let { (it.getOrNull(1) as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content }
            .orEmpty()
    }
    val start = data.indexOf(CHAPTERS_KEY).takeIf { it >= 0 }?.plus(CHAPTERS_KEY.length - 1)
        ?: throw Exception("Could not find the chapter list")
    var depth = 0
    var inString = false
    var escaped = false
    for (i in start until data.length) {
        val c = data[i]
        if (escaped) {
            escaped = false
        } else if (inString) {
            if (c == '\\') {
                escaped = true
            } else if (c == '"') {
                inString = false
            }
        } else if (c == '"') {
            inString = true
        } else if (c == '[') {
            depth++
        } else if (c == ']' && --depth == 0) {
            return data.substring(start, i + 1).parseAs()
        }
    }
    throw Exception("Could not read the chapter list")
}
