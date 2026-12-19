package eu.kanade.tachiyomi.extension.all.lunaranime

import android.util.Base64
import keiyoushi.utils.aesCbc
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.decodeHex
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.security.GeneralSecurityException

class PageKeys(val axis: String, val pitch: String)

// The constants are read from the site's scripts
class PageKeysReader private constructor(
    private val salt: String,
    private val tag: String,
    private val magic: List<Int>,
) {
    fun read(props: JsonElement): PageKeys? {
        if (props !is JsonObject) return null
        val texts = props.mapNotNull { (name, value) -> (value as? JsonPrimitive)?.contentOrNull?.let { name to it } }.toMap()
        val bytes = texts.firstNotNullOfOrNull { (name, value) -> open(name, value, texts) } ?: return null
        if (bytes.size < HEADER_SIZE || bytes.take(magic.size) != magic) return null
        val (axisSize, pitchSize) = bytes.subList(magic.size, HEADER_SIZE).chunked(2) { (high, low) -> (high shl 8) or low }
        val text = bytes.drop(HEADER_SIZE).joinToString("") { it.toChar().toString() }
        return PageKeys(text.take(axisSize), text.drop(axisSize).take(pitchSize))
    }

    private fun open(name: String, value: String, texts: Map<String, String>): List<Int>? {
        val sealed = try {
            Base64.decode(value.reversed(), Base64.DEFAULT)
        } catch (_: IllegalArgumentException) {
            return null
        }
        val fields = sealed.mask("$salt|$name|").split("|")
        if (fields.size != 6 || fields[0] != tag) return null

        val (seed, factor, step) = fields.subList(1, 4).map { it.toLong(16) }
        val (operations, names) = fields.subList(4, 6)
        val program = operations.chunked(3) { it[0].digitToInt(16) to it.substring(1).toInt(16) }.asReversed()
        val bytes = names.split(".").joinToString("") { texts[it].orEmpty() }.decodeHex()
        var state = seed
        var previous = 0
        return bytes.mapIndexed { index, byte ->
            state = (state * factor + step) and 0xFF
            val sealedByte = byte.toInt() and 0xFF
            program.fold(sealedByte xor previous) { x, (operation, argument) ->
                undo(operation, argument, x, index, state.toInt()) and 0xFF
            }.also { previous = sealedByte }
        }
    }

    private fun undo(operation: Int, argument: Int, x: Int, index: Int, state: Int): Int = when (operation) {
        0 -> x xor argument
        1 -> x - argument
        2 -> (argument and 7).coerceAtLeast(1).let { (x ushr it) or (x shl (8 - it)) }
        3 -> (x shl 4) or (x ushr 4)
        4 -> x xor state
        5 -> x xor (index * (argument or 1) + argument)
        6 -> x.inv()
        else -> argument - x
    }

    companion object {
        // Three magic bytes, then the sizes of the two keys
        private const val HEADER_SIZE = 7

        private val SALT_REGEX = Regex(""""([0-9a-f]{32})\|"\+""")
        private val TAG_REGEX = Regex("""6!==$NAME\.length\|\|"([^"]+)"!==$NAME\[0\]""")
        private val MAGIC_REGEX = Regex("""=$NAME\("(\d+,\d+,\d+)"\),$NAME=$NAME\("\d+,\d+,\d+"\)""")

        fun from(script: String): PageKeysReader? {
            val (salt, tag, magic) = listOf(SALT_REGEX, TAG_REGEX, MAGIC_REGEX).map { it.find(script)?.groupValues?.get(1) ?: return null }
            return PageKeysReader(salt, tag, magic.split(",").map { it.toInt() })
        }
    }
}

// The constants are read from the site's scripts
class PageListCodec private constructor(
    private val salt: String,
    private val tokenStep: Int,
    private val keyStep: Int,
    private val keyOffset: Int,
    private val nonceIndex: Int,
    private val fieldNames: Map<String, String>,
) {
    // [token] is the last path segment of the request, [response] its answer
    fun open(token: String, response: String, keys: PageKeys): PageList {
        val nonce = nonceOf(token, keys)
        val received = parse(response)
        val sealed = received.data?.sessionData ?: return PageList(received, pages(received, nonce))
        val list = listOf("${keys.axis}\u0001$nonce\u0001$salt", "${keys.axis}\u0001$nonce")
            .firstNotNullOfOrNull { decrypt(Base64.decode(sealed, Base64.DEFAULT), it) }
            ?.let(::parse) ?: error("Could not open the page list")
        return PageList(list, pages(list, nonce))
    }

    private fun parse(text: String): LunarPageList = text.parseAs<JsonElement>().named().parseAs()

    private fun nonceOf(token: String, keys: PageKeys): String {
        val digest = "${keys.axis}\u0001${keys.pitch}\u0001$salt".sha256()
        val key = List(maxOf(keys.axis.length, keys.pitch.length)) { i ->
            val mask = digest[i % digest.size].toInt() xor (i * keyStep + keyOffset)
            keys.axis[i % keys.axis.length].code xor keys.pitch[i % keys.pitch.length].code xor mask
        }
        val bytes = Base64.decode(token, Base64.URL_SAFE)
        val start = bytes[0].toInt() and 0xFF
        val text = CharArray(bytes.size - 1) { i ->
            val mask = key[(i + start) % key.size] xor (start + i * tokenStep)
            ((bytes[i + 1].toInt() xor mask) and 0xFF).toChar()
        }
        return String(text).split("|")[nonceIndex]
    }

    private fun decrypt(sealed: ByteArray, password: String): String? = try {
        sealed.aesDecrypt(aesCbc(password.sha256(), ByteArray(16))).decodeToString().takeIf { it.startsWith("{") }
    } catch (_: GeneralSecurityException) {
        null
    }

    private fun JsonElement.named(): JsonElement = when (this) {
        is JsonObject -> JsonObject(entries.associate { (key, value) -> (fieldNames[key] ?: key) to value.named() })
        is JsonArray -> JsonArray(map { it.named() })
        else -> this
    }

    // The images in reading order, without the ones the reader skips
    private fun pages(list: LunarPageList, nonce: String): List<ReaderPage> {
        val tag = "trap1|$salt|$nonce".sha256().take(5).joinToString("") { ((it.toInt() and 0xFF) % 36).toString(36) }
        val images = list.data?.images.orEmpty()
        val veils = list.veil.orEmpty()
        val kept = images.indices.filterNot { images[it].isTrap(tag) }
        val order = order(nonce, kept.size)
        return kept.zip(order)
            .sortedBy { (_, page) -> page }
            .map { (index, page) ->
                val veil = veils.getOrNull(index)?.ifEmpty { null }
                ReaderPage(images[index], veil?.let { openVeil(it, page, nonce, tag) })
            }
    }

    private fun String.isTrap(tag: String): Boolean {
        val name = substringBefore("?").substringAfterLast("/")
        return "/api/manga/pg/" in this || ("_page_" in name && name.substringBeforeLast(".").endsWith("_$tag"))
    }

    // The place of each received image in the chapter
    private fun order(nonce: String, size: Int): List<Int> {
        val order = MutableList(size) { it }
        val stream = keystream("shuf1|$salt|$nonce|", size * 2)
        for (i in order.indices) {
            val pick = i + (((stream[i * 2].toInt() and 0xFF) shl 8) or (stream[i * 2 + 1].toInt() and 0xFF)) % (size - i)
            order[i] = order[pick].also { order[pick] = order[i] }
        }
        return order
    }

    // The address, with the file's key in its fragment if it has one
    private fun openVeil(address: String, page: Int, nonce: String, tag: String): String {
        val sealed = address.substringAfter("/v_${tag}_", "").removeSuffix(".svg")
        val plain = if (sealed.isEmpty()) address else sealed.decodeHex().mask("veil1|$salt|$nonce|$page|")
        return plain.replace("\t", "#")
    }

    companion object {
        // Its number in the script's list of fields
        private const val NONCE_FIELD = 1

        private val STEPS_REGEX = Regex("""=Number\("(\d+)"\),$NAME=Number\("(\d+)"\),$NAME=Number\("(\d+)"\),$NAME=String\("([\d,]+)"\)""")
        private val SALT_REGEX = Regex("""",0,"([0-9a-f]{32})"""")
        private val FIELD_NAME_REGEX = Regex("""\["(\w+)",(?:"(\w+)"|\(\(\.\.\.$NAME\)=>$NAME\.join\("_"\)\)\(([^)]+)\))\]""")

        fun from(script: String): PageListCodec? {
            val steps = STEPS_REGEX.find(script) ?: return null
            val (tokenStep, keyStep, keyOffset, fields) = steps.destructured
            val module = script.substring(steps.range.last)
            return PageListCodec(
                salt = SALT_REGEX.find(module)?.groupValues?.get(1) ?: return null,
                tokenStep = tokenStep.toInt(),
                keyStep = keyStep.toInt(),
                keyOffset = keyOffset.toInt(),
                nonceIndex = fields.split(",").indexOf("$NONCE_FIELD"),
                fieldNames = FIELD_NAME_REGEX.findAll(module.substringBefore("Object.hasOwn")).associate { match ->
                    val (alias, name, words) = match.destructured
                    alias to name.ifEmpty { words.split(",").joinToString("_") { it.trim('"') } }
                },
            )
        }
    }
}

class PageList(private val list: LunarPageList, val pages: List<ReaderPage>) {
    val isComingSoon get() = list.data?.isComingSoon == true

    // The page asks for another one by itself
    val isRenewed get() = list.cacheStatus == "revalidate" || pages.isEmpty()

    val language get() = list.data?.language

    // False for a list of other images
    val isChapter get() = list.slug != "unknown" &&
        pages.any { "/api/cdn/p/" !in it.url } &&
        (pages.size < 2 || pages.any { it.veil != null } || pages.map { it.nameOffsets() }.distinct().singleOrNull() == null)
}

class ReaderPage(val url: String, val veil: String?) {
    // How far each character at the end of the file name is from the page number, or null for other names
    internal fun nameOffsets(): List<Int>? {
        val (number, end) = NAME_END_REGEX.find(url)?.destructured ?: return null
        return end.map { (it.digitToInt(36) - number.toInt()).mod(36) }
    }

    companion object {
        private val NAME_END_REGEX = Regex("""_page_(\d+)_([0-9a-z]{5})\.\w+$""")
    }
}

// A minified variable name
private const val NAME = """[\w$]+"""

// SHA-256 of the prefix and a counter, block after block
private fun keystream(prefix: String, size: Int): ByteArray {
    val blocks = List(size / 32 + 1) { "$prefix$it".sha256() }
    return ByteArray(size) { blocks[it / 32][it % 32] }
}

private fun ByteArray.mask(prefix: String): String {
    val stream = keystream(prefix, size)
    return String(CharArray(size) { ((this[it].toInt() xor stream[it].toInt()) and 0xFF).toChar() })
}
