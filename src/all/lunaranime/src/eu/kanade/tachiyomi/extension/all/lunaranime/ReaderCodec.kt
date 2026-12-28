package eu.kanade.tachiyomi.extension.all.lunaranime

import app.cash.quickjs.QuickJs
import keiyoushi.utils.aesCbc
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.decodeHex
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import keiyoushi.utils.toJsonString
import kotlinx.serialization.Serializable
import org.jsoup.nodes.Document
import java.security.GeneralSecurityException
import kotlin.io.encoding.Base64

// The module of the site that a page gives its keys to. It also holds the constants and the field names of the page lists.
class ReaderModule private constructor(
    private val id: String,
    private val props: String,
    private val script: String,
) {
    // [token] is the last path segment of the request, [response] its answer
    fun open(token: String, response: String): PageList = QuickJs.create().use { engine ->
        fun rename(function: String, json: String) = (engine.evaluate("rename('$function', ${json.toJsonString()})") as String).parseAs<LunarPageList>()

        engine.evaluate(javaClass.getResource(RUNTIME)!!.readText())
        engine.evaluate(script)
        val codec = (engine.evaluate("read($id, $props)") as String).parseAs<PageListCodec>()
        val nonce = codec.nonceOf(token)
        val received = rename("y", response)
        val list = received.data?.sessionData?.let { rename("i", codec.decrypt(it, nonce)) } ?: received
        PageList(list, codec.pages(list, nonce))
    }

    companion object {
        // [load] returns the script at a path
        suspend fun from(page: Document, load: suspend (String) -> String): ReaderModule? {
            val flight = page.select("script:containsData(__next_f.push)")
                .mapNotNull { PUSH_REGEX.find(it.data()) }
                .joinToString("") { it.groupValues[1].parseAs<String>() }
            val elements = ELEMENT_REGEX.findAll(flight).filter { KEY_REGEX.findAll(it.value).count() > 1 }.toList()
            val row = elements.firstOrNull()?.groupValues?.get(1) ?: return null
            val (id, chunks) = Regex("""\b$row:I\[(\d+),\[([^\]]*)\]""").find(flight)?.destructured ?: return null
            // The last one is its own
            val chunk = chunks.substringAfterLast(",").trim('"')
            val path = if (chunk.startsWith("$")) {
                Regex("""\b${chunk.drop(1)}:"([^"]+)"""").find(flight)?.groupValues?.get(1) ?: return null
            } else {
                chunk
            }
            return ReaderModule(id, elements.joinToString(prefix = "[", postfix = "]") { it.groupValues[2] }, load(path))
        }

        private val PUSH_REGEX = Regex("""__next_f\.push\(\[1,(".*")\]\)""", RegexOption.DOT_MATCHES_ALL)
        private val ELEMENT_REGEX = Regex(""""\${'$'}L([0-9a-f]+)",[^,]+,(\{(?:"\w+":(?:"[^"]*"|\d+),?)+\})""")
        private val KEY_REGEX = Regex(""""[0-9a-f]{64,}"""")

        private const val RUNTIME = "/assets/reader-module.js"
    }
}

@Serializable
class PageListCodec(
    private val axis: String,
    private val pitch: String,
    private val salt: String,
    private val secret: String,
    private val tokenStep: Int,
    private val keyStep: Int,
    private val keyOffset: Int,
    private val fields: List<Int>,
) {
    fun nonceOf(token: String): String {
        val digest = "${axis}\u0001${pitch}\u0001$salt".sha256()
        val key = List(maxOf(axis.length, pitch.length)) { i ->
            val mask = digest[i % digest.size].toInt() xor (i * keyStep + keyOffset)
            axis[i % axis.length].code xor pitch[i % pitch.length].code xor mask
        }
        val bytes = Base64.UrlSafe.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(token)
        val start = bytes[0].toInt() and 0xFF
        val text = CharArray(bytes.size - 1) { i ->
            val mask = key[(i + start) % key.size] xor (start + i * tokenStep)
            ((bytes[i + 1].toInt() xor mask) and 0xFF).toChar()
        }
        return text.concatToString().split("|")[fields.indexOf(NONCE_FIELD)]
    }

    fun decrypt(sealed: String, nonce: String): String {
        val bytes = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(sealed)
        return listOf("$axis\u0001$nonce$secret", "$axis\u0001$nonce").firstNotNullOfOrNull { password ->
            try {
                bytes.aesDecrypt(aesCbc(password.sha256(), ByteArray(16))).decodeToString().takeIf { it.startsWith("{") }
            } catch (_: GeneralSecurityException) {
                null
            }
        } ?: error("Could not open the page list")
    }

    // The images in reading order, without the ones the reader skips
    fun pages(list: LunarPageList, nonce: String): List<ReaderPage> {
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
        // Its number in the list of fields
        private const val NONCE_FIELD = 1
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
        (pages.any { it.veil != null } || !isShuffled)

    private val isShuffled: Boolean get() {
        val pairs = pages.mapNotNull { it.number }.zipWithNext()
        return pairs.count { (page, next) -> next < page } > pairs.size / 4
    }
}

class ReaderPage(val url: String, val veil: String?) {
    // The one in the file name, which old files don't have
    internal val number get() = NUMBER_REGEX.find(url)?.groupValues?.get(1)?.toInt()

    companion object {
        private val NUMBER_REGEX = Regex("""_page_(\d+)_""")
    }
}

// SHA-256 of the prefix and a counter, block after block
private fun keystream(prefix: String, size: Int): ByteArray {
    val blocks = List(size / 32 + 1) { "$prefix$it".sha256() }
    return ByteArray(size) { blocks[it / 32][it % 32] }
}

private fun ByteArray.mask(prefix: String): String {
    val stream = keystream(prefix, size)
    return CharArray(size) { ((this[it].toInt() xor stream[it].toInt()) and 0xFF).toChar() }.concatToString()
}
