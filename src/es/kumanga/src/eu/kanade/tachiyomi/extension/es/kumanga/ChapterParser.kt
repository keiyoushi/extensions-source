package eu.kanade.tachiyomi.extension.es.kumanga

import keiyoushi.source.model.SChapter
import keiyoushi.utils.parseAs
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.io.encoding.Base64
import kotlin.math.abs

@Serializable
internal class RenderedChapterDto(
    private val url: String,
    private val name: String,
    private val number: String,
) {
    fun toSChapter() = SChapter(
        url = url,
        name = name,
        number = number.toDoubleOrNull() ?: Double.NaN,
    )
}

internal object ChapterParser {

    private val CHAPTER_NUMBER_REGEX = Regex("""^\d+(?:\.\d+)?$""")
    private val HIDDEN_STYLE_REGEX = Regex(
        """(?:display\s*:\s*none|visibility\s*:\s*hidden|opacity\s*:\s*0(?:\.0+)?(?:\s*;|\s*$))""",
        RegexOption.IGNORE_CASE,
    )
    private val BASE64_JSON_ARRAY_REGEX = Regex("""["']((?:W3[stuv]|WyB7)[A-Za-z0-9+/=_-]{8,})["']""")
    private val KNOWN_NUMBER_KEYS = setOf("NumCap", "kxN")
    private val KNOWN_TITLE_KEYS = listOf("title", "titulo", "name")
    private val BASE64_STD = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)
    private val BASE64_URL = Base64.UrlSafe.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)

    fun parseChapters(document: Document, mangaId: Int, expectedTotal: Int? = null): List<SChapter> {
        val listed = parseListedChapters(document, mangaId)
        if (expectedTotal != null && listed.size >= expectedTotal) return listed

        val expectedExtra = expectedTotal?.let { (it - listed.size).coerceAtLeast(0) }
        val others = parseEmbeddedChapters(document, mangaId, listed, expectedExtra)
        return (listed + others).distinctBy { it.url }
    }

    fun parseListedChapters(document: Document, mangaId: Int): List<SChapter> {
        val prefix = "/manga/$mangaId/capitulo/"
        return document.select("a[href*=$prefix]")
            .asSequence()
            .filterNot { it.isHiddenElement() }
            .mapNotNull { element ->
                val url = element.absUrl("href").toHttpUrlOrNull() ?: return@mapNotNull null
                val segments = url.pathSegments.filter(String::isNotEmpty)
                if (segments.size != 4 || segments[0] != "manga" || segments[1].toIntOrNull() != mangaId || segments[2] != "capitulo") {
                    return@mapNotNull null
                }
                val rawNumber = segments[3]
                SChapter(
                    url = url.encodedPath,
                    name = element.extractChapterName(rawNumber),
                    number = rawNumber.toDoubleOrNull() ?: Double.NaN,
                )
            }
            .distinctBy { it.url }
            .toList()
    }

    fun parseEmbeddedChapters(
        document: Document,
        mangaId: Int,
        listed: List<SChapter>,
        expectedExtraCount: Int? = null,
    ): List<SChapter> {
        val listedNumbers = listed.mapNotNull { it.number?.takeUnless(Double::isNaN) }.toSet()
        val listedLast = listed.lastOrNull()?.number?.takeUnless(Double::isNaN)

        val candidates = document.select("script:not([src])")
            .asSequence()
            .flatMap { extractCandidateArrays(it.data()) }
            .mapNotNull { parseChapterArray(it, mangaId, listedNumbers, listedLast, expectedExtraCount) }
            .toList()

        return candidates.maxByOrNull { it.score }?.chapters.orEmpty()
    }

    private fun extractCandidateArrays(script: String): Sequence<JsonArray> = sequence {
        for (raw in extractBracketArrays(script)) {
            parseJsonArrayOrNull(raw)?.let { yield(it) }
        }
        for (match in BASE64_JSON_ARRAY_REGEX.findAll(script)) {
            val decoded = decodeBase64OrNull(match.groupValues[1]) ?: continue
            parseJsonArrayOrNull(decoded)?.let { yield(it) }
        }
    }

    private fun extractBracketArrays(script: String): Sequence<String> = sequence {
        var i = 0
        val length = script.length
        while (i < length) {
            if (script[i] == '[') {
                var j = i + 1
                while (j < length && script[j].isWhitespace()) j++
                if (j < length && script[j] == '{') {
                    val prevQuote = if (i > 0 && (script[i - 1] == '"' || script[i - 1] == '\'')) script[i - 1] else null
                    val end = if (prevQuote != null) {
                        findClosingQuote(script, i, prevQuote)
                    } else {
                        findMatchingBracket(script, i)
                    }
                    if (end != -1) {
                        val raw = if (prevQuote != null) {
                            unescapeJsString(script.substring(i, end))
                        } else {
                            script.substring(i, end + 1)
                        }
                        yield(raw)
                        i = end + 1
                        continue
                    }
                }
            }
            i++
        }
    }

    private fun findClosingQuote(text: String, start: Int, quote: Char): Int {
        var escaped = false
        for (i in start until text.length) {
            val c = text[i]
            if (escaped) {
                escaped = false
            } else if (c == '\\') {
                escaped = true
            } else if (c == quote) {
                return i
            }
        }
        return -1
    }

    private fun unescapeJsString(raw: String): String = buildString(raw.length) {
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                when (val next = raw[i + 1]) {
                    '"', '\'', '\\', '/' -> append(next)
                    'n' -> append('\n')
                    'r' -> append('\r')
                    't' -> append('\t')
                    else -> {
                        append(c)
                        append(next)
                    }
                }
                i += 2
            } else {
                append(c)
                i++
            }
        }
    }

    private fun findMatchingBracket(text: String, start: Int): Int {
        var depth = 0
        var inString = false
        var quote = '\u0000'
        var escaped = false
        for (i in start until text.length) {
            val c = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == quote) {
                    inString = false
                }
                continue
            }
            when (c) {
                '"', '\'' -> {
                    inString = true
                    quote = c
                }
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun parseJsonArrayOrNull(raw: String): JsonArray? = try {
        raw.trim().parseAs<JsonArray>()
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun decodeBase64OrNull(encoded: String): String? {
        val decoder = if ('-' in encoded || '_' in encoded) BASE64_URL else BASE64_STD
        return try {
            decoder.decode(encoded).decodeToString()
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private class ParsedCandidate(
        val chapters: List<SChapter>,
        val score: Int,
    )

    private fun parseChapterArray(
        array: JsonArray,
        mangaId: Int,
        listedNumbers: Set<Double>,
        listedLast: Double?,
        expectedExtraCount: Int?,
    ): ParsedCandidate? {
        if (array.isEmpty()) return null
        val objects = array.map { it as? JsonObject ?: return null }
        if ("@context" in objects.first() || "@type" in objects.first()) return null

        val commonKeys = objects.map { it.keys }.reduce { acc, keys -> acc intersect keys }
        if (commonKeys.isEmpty()) return null

        val numberCandidates = commonKeys.filter { key ->
            objects.all { obj ->
                val primitive = obj[key] as? JsonPrimitive ?: return@all false
                primitive !is JsonNull && CHAPTER_NUMBER_REGEX.matches(primitive.content.trim())
            }
        }
        if (numberCandidates.isEmpty()) return null

        val listedMin = listedNumbers.minOrNull()
        val listedMax = listedNumbers.maxOrNull()

        var bestKey: String? = null
        var bestKeyScore = Int.MIN_VALUE
        for (key in numberCandidates) {
            val score = scoreNumberKey(key, objects, listedNumbers, listedMin, listedMax, listedLast)
            if (score > bestKeyScore) {
                bestKeyScore = score
                bestKey = key
            }
        }
        if (bestKey == null || bestKeyScore < 120) return null

        val allKeys = objects.flatMapTo(mutableSetOf()) { it.keys } - bestKey
        val titleKey = KNOWN_TITLE_KEYS.firstOrNull { it in allKeys }
            ?: allKeys.firstOrNull { key ->
                val allStringOrNull = objects.all { obj ->
                    val value = obj[key]
                    value == null || value is JsonNull || (value is JsonPrimitive && value.isString)
                }
                if (!allStringOrNull) return@firstOrNull false
                objects.any { obj ->
                    val content = (obj[key] as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.content?.trim()
                    !content.isNullOrEmpty() && !CHAPTER_NUMBER_REGEX.matches(content)
                }
            }

        val chapters = objects.map { obj ->
            val rawNumber = (obj[bestKey] as JsonPrimitive).content.trim()
            val title = titleKey?.let { key ->
                (obj[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.takeIf(String::isNotEmpty)
            }
            SChapter(
                url = "/manga/$mangaId/capitulo/$rawNumber",
                name = buildString {
                    append("Capítulo ", rawNumber)
                    if (title != null) append(": ", title)
                },
                number = rawNumber.toDoubleOrNull() ?: Double.NaN,
            )
        }

        var arrayScore = bestKeyScore + chapters.size.coerceAtMost(50)
        if (expectedExtraCount != null && expectedExtraCount > 0) {
            if (chapters.size == expectedExtraCount) {
                arrayScore += 200
            } else if (abs(chapters.size - expectedExtraCount) <= 2) {
                arrayScore += 80
            }
        }
        return ParsedCandidate(chapters, arrayScore)
    }

    private fun scoreNumberKey(
        key: String,
        objects: List<JsonObject>,
        listedNumbers: Set<Double>,
        listedMin: Double?,
        listedMax: Double?,
        listedLast: Double?,
    ): Int {
        val primitives = objects.map { it[key] as JsonPrimitive }
        val values = primitives.mapNotNull { it.content.trim().toDoubleOrNull() }
        if (values.size != objects.size) return Int.MIN_VALUE

        val uniqueCount = values.toSet().size
        if (uniqueCount == 1 && values.size > 1) return Int.MIN_VALUE

        var score = 0
        if (uniqueCount == values.size) score += 100
        if (key in KNOWN_NUMBER_KEYS) score += 20
        if (primitives.all { it.isString }) score += 10

        val arrMin = values.min()
        val arrMax = values.max()

        if (listedNumbers.isNotEmpty()) {
            val overlap = values.count { it in listedNumbers }
            score += if (overlap == 0) 40 else -overlap * 20

            val gapBelow = if (listedMin != null && arrMax < listedMin) listedMin - arrMax else Double.POSITIVE_INFINITY
            val gapAbove = if (listedMax != null && arrMin > listedMax) arrMin - listedMax else Double.POSITIVE_INFINITY
            val minGap = minOf(gapBelow, gapAbove)
            if (minGap <= 5.0) {
                score += 120
            } else if (minGap <= 25.0) {
                score += 60
            } else if (key !in KNOWN_NUMBER_KEYS) {
                score -= 80
            }

            if (listedLast != null && abs(listedLast - values.first()) <= 5.0) {
                score += 30
            }
        }

        if (arrMin in 0.0..10.0) {
            score += 30
        } else if (arrMin > 10_000.0) {
            score -= 60
        }

        if (values.size > 1) {
            val isDesc = values.zipWithNext().all { (a, b) -> a >= b }
            val isAsc = values.zipWithNext().all { (a, b) -> a <= b }
            if (isDesc || isAsc) score += 20
        }

        return score
    }

    private fun Element.isHiddenElement(): Boolean = generateSequence(this) { it.parent() }.any { element ->
        element.hasAttr("hidden") ||
            element.hasClass("d-none") ||
            HIDDEN_STYLE_REGEX.containsMatchIn(element.attr("style"))
    }

    private fun Element.extractChapterName(rawNumber: String): String {
        val rawParts = allElements
            .asSequence()
            .filter { it !== this && !it.isHiddenElement() }
            .mapNotNull { it.ownText().takeIf(String::isNotEmpty) }
            .toList()
            .ifEmpty { listOfNotNull(ownText().takeIf(String::isNotEmpty)) }

        val parts = if (
            rawParts.size >= 2 &&
            (rawParts[0].equals("Capítulo", ignoreCase = true) || rawParts[0].equals("Capitulo", ignoreCase = true)) &&
            CHAPTER_NUMBER_REGEX.matches(rawParts[1])
        ) {
            listOf("${rawParts[0]} ${rawParts[1]}") + rawParts.drop(2)
        } else {
            rawParts
        }

        return parts
            .map { it.removeSuffix(":").trim() }
            .filter(String::isNotEmpty)
            .joinToString(": ")
            .ifEmpty { "Capítulo $rawNumber" }
    }
}
