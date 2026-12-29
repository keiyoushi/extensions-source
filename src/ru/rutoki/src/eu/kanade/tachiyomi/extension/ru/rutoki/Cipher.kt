package eu.kanade.tachiyomi.extension.ru.rutoki

import app.cash.quickjs.QuickJs
import keiyoushi.utils.xor
import okhttp3.FormBody
import kotlin.io.encoding.Base64

/** The site client's request and response encoding for its `/re/` endpoints */
object Cipher {

    private val LATIN1 = Charsets.ISO_8859_1

    /** Session token from a listing page's `#jwprqzo[data-kyhwme]` */
    fun sessionToken(blob: String): String = unwrap(blob.replace("^2", "1"), "pe")

    /** The reader's `e.php` request token from a chapter page's `#xftgmd[data-kyhwme]`; the reader replaces only the first `^2` */
    fun readerToken(blob: String): String = unwrap(blob.replaceFirst("^2", "1"), "ma")
        .replace(READER_TIMER_SUFFIX, "")
        .replace(READER_FLAG_SUFFIX, "")

    fun searchBody(token: String, query: String, include: Set<Int>, exclude: Set<Int>): FormBody = body("$token|${escape(normalize(query))}.${genreBits(include)}.${genreBits(exclude)}", "qw")

    fun latestBody(token: String, offset: Int, type: String): FormBody = body("$token.$offset.$type", "ts")

    fun readerBody(token: String): FormBody = body(token, "ka")

    fun decodeSearch(token: String, response: String): String = decode(response, "bHdvaWlpSWxAI2FxTSErNA==", "j&Wd", token, "m0Qo")

    fun decodeLatest(token: String, response: String): String = decode(response, "UGU8M1F4LV5NUzMpY0BjTw==", "gl\$3", token, "qp~c")

    fun decodeReader(token: String, response: String): String = decode(response, "JWRBSig8WyEqTWZFXjR4RA==", "9Gm#", token, "40@3")

    private fun unwrap(blob: String, key: String): String {
        // The blob is a reversed JS string expression
        val encoded = QuickJs.create().use { it.evaluate("String(${"\"$blob\"".reversed()})") as String }
        return Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(encoded).xor(key.toByteArray(LATIN1)).toString(LATIN1)
    }

    private fun body(plain: String, key: String): FormBody {
        val encoded = Base64.encode(plain.toByteArray(LATIN1).xor(key.toByteArray(LATIN1)))
        return FormBody.Builder().add("e", encoded).build()
    }

    private fun decode(response: String, fixedKey: String, prefix: String, token: String, suffix: String): String {
        val sessionKey = prefix + token.substringBefore('.') + suffix
        return Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(response)
            .xor(Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(fixedKey))
            .xor(sessionKey.toByteArray(LATIN1))
            .decodeToString()
    }

    /** One character per genre chip index, "0" when none is set */
    private fun genreBits(genres: Set<Int>): String {
        if (genres.isEmpty()) return "0"
        val bits = CharArray(maxOf(GENRE_BITS, genres.max() + 1)) { '0' }
        genres.forEach { bits[it] = '1' }
        return bits.concatToString()
    }

    private fun normalize(query: String): String {
        var text = query.replace('’', '\'')
        text = OUTSIDE_SCRIPTS.replace(text, "").take(42)
        text = DISALLOWED.replace(text, " ").replace('.', '@').trim()
        if (text.length > 36) {
            val lastSpace = text.lastIndexOf(' ')
            if (lastSpace > 36) text = text.substring(0, lastSpace)
        }
        return text
    }

    private fun escape(query: String): String = buildString {
        query.forEach { char ->
            if (ESCAPED_RANGES.any { char.code in it }) append("\\u").append(char.code.toString(16).padStart(4, '0')) else append(char)
        }
    }

    private const val GENRE_BITS = 36

    private val READER_TIMER_SUFFIX = Regex("""\.[\dc]+$""")
    private val READER_FLAG_SUFFIX = Regex("""\.\d$""")

    private val OUTSIDE_SCRIPTS = Regex(
        """[^\u0000-\u007Fㄱ-힝Ѐ-ӿ　-〿぀-ゟ゠-ヿ一-鿿＀-ﾟ]""",
        RegexOption.IGNORE_CASE,
    )
    private val DISALLOWED = Regex(
        """[^a-z0-9,?!.\-&%+ㄱ-힝 а-яёА-ЯЁ　-〿぀-ゟ゠-ヿ一-鿿＀-ﾟ]""",
        RegexOption.IGNORE_CASE,
    )
    private val ESCAPED_RANGES = listOf(0x0400..0x04FF, 0x3000..0x303F, 0x3040..0x309F, 0x30A0..0x30FF, 0x3131..0xD79D, 0xFF00..0xFF9F)
}
