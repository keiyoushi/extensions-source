package eu.kanade.tachiyomi.extension.pt.xxxyaoi

import app.cash.quickjs.QuickJs
import app.cash.quickjs.QuickJsException
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonString
import kotlinx.serialization.SerializationException
import okio.ByteString.Companion.decodeBase64
import org.jsoup.nodes.Document
import java.io.IOException

internal const val READER_CHANGED = "Não foi possível ler as páginas do capítulo, atualize a extensão"

private const val LIBRARY_CHANGED = "Não foi possível ler a biblioteca do site, atualize a extensão"

private const val CONFIG_PREFIX = "v3~"

internal fun Document.libraryConfig(): LibraryConfig {
    val encoded = selectFirst("#xyaoi-cards-container")?.attributes()
        ?.firstNotNullOfOrNull { it.value.takeIf { value -> value.startsWith(CONFIG_PREFIX) } }
    val json = encoded?.removePrefix(CONFIG_PREFIX)?.reversed()?.decodeBase64()?.utf8() ?: throw IOException(LIBRARY_CHANGED)
    return try {
        json.parseAs()
    } catch (e: SerializationException) {
        throw IOException(LIBRARY_CHANGED, e)
    }
}

internal fun LibraryConfig.checksum(page: Int, search: String, status: String, genre: String) = page * pageFactor +
    search.codePointCount(0, search.length) * searchFactor +
    status.length * statusFactor +
    genre.length * genreFactor +
    checksumBase

/** A base64 value whose decoded bytes are reversed. */
internal fun String.decodeReversed() = decodeBase64()?.toByteArray()?.reversedArray()?.decodeToString()

/** The chapter reader's inline script: its page list, image request headers and Turnstile sitekey. */
internal class Reader private constructor(private val script: String, private val orchestration: MatchResult) {

    val siteKey: String = SITE_KEY.find(script)?.groupValues?.get(1)?.decodeAtob() ?: throw IOException(READER_CHANGED)

    val imageHeaders: Map<String, String> = IMAGE_HEADER.findAll(script)
        .associate { it.groupValues[1].decodeAtob() to it.groupValues[2] }
        .ifEmpty { throw IOException(READER_CHANGED) }

    /** The page image urls in reading order, decoded by the reader's own functions. */
    fun pageUrls(origin: String): List<String> {
        val (data, function, part1, part2, keyPrefix, id, iv, keyField) = orchestration.destructured
        val literals = LITERAL.findAll(script).associate { it.groupValues[1] to it.groupValues[2] }
        fun literal(name: String) = literals[name] ?: throw IOException(READER_CHANGED)
        val split = SPLIT.findAll(script).firstOrNull { it.groupValues[1] == data } ?: throw IOException(READER_CHANGED)
        val (_, list, count) = split.destructured
        val (marker, prefix) = MARKER.find(script)?.destructured ?: throw IOException(READER_CHANGED)
        val code = """
            var window = {};
            ${FUNCTION.findAll(script).joinToString("\n") { functionSource(it.range.first) }}
            var data = JSON.parse($function(${literal(part1)} + ${literal(part2)}, ${keyPrefix.toJsonString()} + ${literal(id)}, ${literal(iv)}));
            var key = data[${keyField.toJsonString()}];
            JSON.stringify(data[${list.toJsonString()}].slice(data[${count.toJsonString()}]).map(function (entry) {
                var url = $function(entry, key, ${literal(iv)});
                return url.charAt(0) === ${marker.toJsonString()} ? ${(origin + prefix.decodeAtob()).toJsonString()} + url.slice(1) : url;
            }));
        """.trimIndent()
        val result = try {
            QuickJs.create().use { it.evaluate(code) }
        } catch (e: QuickJsException) {
            throw IOException(READER_CHANGED, e)
        }
        val urls = (result as? String)?.parseAs<List<String>>()
        if (urls.isNullOrEmpty() || urls.any { IMAGE_PATH !in it }) throw IOException(READER_CHANGED)
        return urls
    }

    private fun functionSource(start: Int): String {
        var depth = 0
        for (i in script.indexOf('{', start) until script.length) {
            when (script[i]) {
                '{' -> depth++
                '}' -> if (--depth == 0) return script.substring(start, i + 1)
            }
        }
        throw IOException(READER_CHANGED)
    }

    companion object {
        fun of(document: Document): Reader? = document.select("script:not([src])").firstNotNullOfOrNull { element ->
            val script = element.data()
            ORCHESTRATION.find(script)?.let { Reader(script, it) }
        }

        private const val IMAGE_PATH = "/WP-manga/data/"

        private fun String.decodeAtob() = decodeBase64()?.utf8() ?: throw IOException(READER_CHANGED)

        private val FUNCTION = Regex("""\bfunction\s+[\w$]+\s*\(""")

        // data = JSON.parse(fn(part1 + part2, 'prefix' + id, iv)); var key = data["field"]
        private val ORCHESTRATION = Regex(
            """(\w+)\s*=\s*JSON\.parse\(\s*(\w+)\(\s*(\w+)\s*\+\s*(\w+)\s*,\s*'([^']*)'\s*\+\s*(\w+)\s*,\s*(\w+)\s*\)\s*\)\s*;\s*var\s+\w+\s*=\s*\1\[\s*"([^"]+)"\s*]""",
        )
        private val LITERAL = Regex("""var\s+(\w+)\s*=\s*("[^"\\]*"|\d+)\s*;""")
        private val SPLIT = Regex("""(\w+)\[\s*"([^"]+)"\s*]\.slice\(\s*0\s*,\s*\1\[\s*"([^"]+)"\s*]\s*\)""")
        private val MARKER = Regex("""\.charAt\(0\)\s*===\s*'(.)'\s*\)\s*\{\s*\w+\s*=\s*window\.location\.origin\s*\+\s*atob\('([^']+)'\)""")
        private val IMAGE_HEADER = Regex("""\w+\[atob\('([^']+)'\)]\s*=\s*'([^']+)'""")
        private val SITE_KEY = Regex("""sitekey\s*:\s*atob\('([^']+)'\)""")
    }
}
