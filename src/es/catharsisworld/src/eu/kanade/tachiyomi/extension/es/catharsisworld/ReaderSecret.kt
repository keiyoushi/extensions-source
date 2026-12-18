package eu.kanade.tachiyomi.extension.es.catharsisworld

import android.util.Base64
import app.cash.quickjs.QuickJs
import eu.kanade.tachiyomi.multisrc.catharsis.READER_CHANGED
import eu.kanade.tachiyomi.multisrc.catharsis.ReaderSigner
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.sha256
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException

// The chapter loader's field name, cut from the signer's secret
internal val ReaderSigner.loaderField get() = "_" + secret.substring(0, 7)

// base64url of a 12-byte IV and the AES-GCM ciphertext
internal fun ReaderSigner.decryptLoader(blob: String): String {
    val bytes = Base64.decode(blob, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    val key = "$secret:h".sha256()
    return bytes.copyOfRange(IV_SIZE, bytes.size).aesDecrypt(aesGcm(key, bytes.copyOf(IV_SIZE))).decodeToString()
}

private const val IV_SIZE = 12

// The reader build's 32-hex h, which the bundle hashes as "<h>:<the chapter page's seed>"
internal object ReaderSecret {
    fun bundleHash(bundle: String, seed: String): String {
        val module = Module(bundle)

        // The module functions that touch WebCrypto
        val secretFns = LinkedHashSet<String>()
        for (m in CRYPTO_REGEX.findAll(bundle)) {
            module.functionEnclosing(m.range.first)?.let { secretFns.add(it) }
        }
        if (secretFns.isEmpty()) throw IOException(READER_CHANGED)

        val provided = setOf("window", "document", "TextEncoder")
        val seen = provided.toMutableSet()

        val suffix = ":$seed"
        val script = buildString {
            append(STUBS.replace(SEED_PLACEHOLDER, jsString(seed))).append('\n')
            // Their module-level dependencies, string tables and decoders included
            module.definitionsFor(secretFns, seen, this)
            // The rotation of each string table they use, with its loops bounded
            for (name in seen.toList()) {
                if (name !in module.tableFunctions) continue
                iifeOrNull(bundle, name)?.let { append(boundLoops(it)).append(";\n") }
            }
            // Each called until one hashes "<hex>:<seed>"
            for (name in secretFns) {
                append("if(!__done){try{var __r_$name=$name();if(__r_$name&&__r_$name.then)__r_$name.catch(function(){});}catch(e){}")
                    .append("if(__pre.some(function(p){return p.slice(-${suffix.length})===${jsString(suffix)}}))__done=true;}\n")
            }
            append("__pre.join(\"\\n\")")
        }

        return evaluate(script).split("\n")
            .firstOrNull { it.endsWith(suffix) && HEX_32_REGEX.matches(it.dropLast(suffix.length)) }
            ?.dropLast(suffix.length)
            ?: throw IOException(READER_CHANGED)
    }

    private const val SEED_PLACEHOLDER = "__SEED__"

    // WebCrypto names, of which a build keeps at least one as a literal
    private val CRYPTO_REGEX = Regex("""\bsubtle\b|\bcrypto\b|\bdigest\b|\bimportKey\b|"SHA-256"""")
    private val HEX_32_REGEX = Regex("""[0-9a-f]{32}""")
    private val FOREVER_FOR_REGEX = Regex("""for\s*\(\s*;\s*;\s*\)""")
    private val FOREVER_WHILE_REGEX = Regex("""while\s*\(\s*(?:!!\[\]|!0|true)\s*\)""")
    private val ASYNC_REGEX = Regex("""async\s+$""")

    // `for(;;)` and `while(true)` capped far above one rotation of the table
    private fun boundLoops(src: String): String = src
        .replace(FOREVER_FOR_REGEX, "for(var __rc=0;__rc<1000000;__rc++)")
        .replace(FOREVER_WHILE_REGEX, "for(var __rc2=0;__rc2<1000000;__rc2++)")

    // A page whose vault holds the seed, and a digest that records its input
    private val STUBS = """
        var __pre=[],__done=false;
        function TextEncoder(){} TextEncoder.prototype.encode=function(s){return s;};
        var window={crypto:{subtle:{
            digest:function(a,d){__pre.push(String(d));return Promise.resolve([]);},
            importKey:function(){return Promise.resolve({});},
            sign:function(){return Promise.resolve([]);},
            decrypt:function(){return Promise.resolve([]);}}}};
        var document={createElement:function(){return {};},documentElement:{},
            getElementById:function(){return {getAttribute:function(){return $SEED_PLACEHOLDER;}};},
            querySelector:function(){return {getAttribute:function(){return $SEED_PLACEHOLDER;},content:$SEED_PLACEHOLDER};}};
    """.trimIndent()

    private fun jsString(s: String): String = JsonPrimitive(s).toString()

    private fun evaluate(script: String): String = try {
        QuickJs.create().use { it.evaluate(script) as String }
    } catch (e: Exception) {
        throw IOException(READER_CHANGED, e)
    }

    private const val FUNCTION_KEYWORD = "function "
    private const val TABLE_PREFIX = "(){const "
    private val DECLARATION_KEYWORDS = listOf("const", "let", "var")
    private val ASSIGNMENT_OPERATORS = listOf(">>>", ">>", "<<", "**", "&&", "||", "??", "-", "+", "*", "/", "%", "&", "|", "^")

    private fun isIdent(c: Char) = c.isLetterOrDigit() || c == '_' || c == '$'

    private val IDENTIFIER_REGEX = Regex("""(?<![\w$])[A-Za-z_$][\w$]*""")
    private val STRING_REGEX = Regex(""""(?:[^"\\]|\\.)*"|'(?:[^'\\]|\\.)*'|`(?:[^`\\]|\\.)*`""")
    private val LOCAL_REGEX = Regex("""(?<![\w$])(?:var|const|let)\s+([\w$]+)|,\s*([\w$]+)\s*=(?![=>])|([\w$]+)\s*=>""")
    private val PARAMETERS_REGEX = Regex("""function\s*[\w$]*\s*\(([^)]*)\)|\(([^()]*)\)\s*=>|catch\s*\(([\w$]+)\)""")
    private val PARAMETER_NAME_REGEX = Regex("""^\s*([A-Za-z_$][\w$]*)""")

    private class Module(private val bundle: String) {
        private val depths = bracketDepths(bundle)
        private val functions = buildMap {
            var i = bundle.indexOf("function ")
            while (i >= 0) {
                if (depths[i] == 0 && (i == 0 || !isIdent(bundle[i - 1]))) {
                    var end = i + FUNCTION_KEYWORD.length
                    while (end < bundle.length && isIdent(bundle[end])) end++
                    if (end > i + FUNCTION_KEYWORD.length && bundle.getOrNull(end) == '(') put(bundle.substring(i + FUNCTION_KEYWORD.length, end), i)
                }
                i = bundle.indexOf("function ", i + 1)
            }
        }
        val asyncFunctions = functions.filter { (_, off) ->
            ASYNC_REGEX.containsMatchIn(bundle.substring(maxOf(0, off - 6), off))
        }.keys

        // Names of the self-rewriting string tables: `function T(){const A=[..];return T=function..}`.
        val tableFunctions = functions.filter { (name, off) ->
            val tableName = off + FUNCTION_KEYWORD.length + name.length + TABLE_PREFIX.length
            if (!bundle.startsWith(TABLE_PREFIX, tableName - TABLE_PREFIX.length)) return@filter false
            var equals = tableName
            while (equals < bundle.length && isIdent(bundle[equals])) equals++
            if (equals == tableName || !bundle.startsWith("=[", equals)) return@filter false
            val body = functionAtOrNull(bundle, off) ?: return@filter false
            "return $name=function" in body
        }.keys

        fun functionEnclosing(offset: Int): String? {
            val entry = functions.entries.filter { it.value <= offset }.maxByOrNull { it.value } ?: return null
            return entry.key.takeIf { functionAt(bundle, entry.value).length + entry.value > offset }
        }

        // The module-level definitions [idents] need, dependencies first
        fun definitionsFor(idents: Set<String>, seen: MutableSet<String>, sb: StringBuilder) {
            fun define(identifier: String) {
                if (!seen.add(identifier)) return
                val function = functions[identifier]
                if (function != null) {
                    val source = functionAt(bundle, function)
                    freeIdentifiers(source).forEach(::define)
                    if (identifier in asyncFunctions) sb.append("async ")
                    sb.append(source).append(";\n")
                    return
                }
                val declaration = declarationValue(identifier) ?: return
                if (assignmentCount(identifier) > 1) {
                    sb.append("var ").append(identifier).append(";\n")
                } else {
                    val source = declarationAt(identifier, declaration)
                    freeIdentifiers(source).forEach(::define)
                    sb.append(source).append(";\n")
                }
            }
            idents.forEach(::define)
        }

        private fun declarationAt(name: String, start: Int): String {
            var i = start
            while (i < bundle.length && !(depths[i] == 0 && (bundle[i] == ',' || bundle[i] == ';'))) i++
            return "var $name=" + bundle.substring(start, i).trim()
        }

        // Offsets of [name] as a whole identifier
        private fun occurrences(name: String) = sequence {
            var i = bundle.indexOf(name)
            while (i >= 0) {
                val before = bundle.getOrNull(i - 1)
                val after = bundle.getOrNull(i + name.length)
                if ((before == null || !isIdent(before)) && (after == null || !isIdent(after))) yield(i)
                i = bundle.indexOf(name, i + 1)
            }
        }

        private fun skipSpaces(from: Int): Int {
            var i = from
            while (i < bundle.length && bundle[i].isWhitespace()) i++
            return i
        }

        // Where the value of the module-level `var|let|const name =` or `,name=` starts
        private fun declarationValue(name: String): Int? = occurrences(name).firstNotNullOfOrNull { i ->
            val equals = skipSpaces(i + name.length)
            if (bundle.getOrNull(equals) != '=' || bundle.getOrNull(equals + 1).let { it == '=' || it == '>' }) return@firstNotNullOfOrNull null
            val start = if (bundle.getOrNull(i - 1) == ',') {
                i - 1
            } else {
                var k = i - 1
                while (k >= 0 && bundle[k].isWhitespace()) k--
                if (k == i - 1) return@firstNotNullOfOrNull null
                DECLARATION_KEYWORDS.firstOrNull { keyword ->
                    val from = k - keyword.length + 1
                    from >= 0 && bundle.startsWith(keyword, from) && (from == 0 || !isIdent(bundle[from - 1]))
                }?.let { k - it.length + 1 } ?: return@firstNotNullOfOrNull null
            }
            (equals + 1).takeIf { depths[start] == 0 }
        }

        // Writes to [name]: plain and compound assignments, ++ and --
        private fun assignmentCount(name: String): Int = occurrences(name).count { i ->
            var k = i - 1
            while (k >= 0 && bundle[k].isWhitespace()) k--
            if (k >= 1 && (bundle.startsWith("++", k - 1) || bundle.startsWith("--", k - 1))) return@count true
            if (bundle.getOrNull(i - 1) == '.') return@count false
            val next = skipSpaces(i + name.length)
            if (bundle.startsWith("++", next) || bundle.startsWith("--", next)) return@count true
            val equals = next + (ASSIGNMENT_OPERATORS.firstOrNull { bundle.startsWith(it, next) }?.length ?: 0)
            bundle.getOrNull(equals) == '=' && bundle.getOrNull(equals + 1).let { it != '=' && it != '>' }
        }
    }

    private fun freeIdentifiers(code: String): Set<String> {
        val bare = code.replace(STRING_REGEX, "\"\"")
        val locals = LOCAL_REGEX.findAll(bare).mapNotNull { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() } } +
            PARAMETERS_REGEX.findAll(bare).flatMap { m ->
                m.groupValues.drop(1).filter { it.isNotEmpty() }.flatMap { it.split(',') }
                    .mapNotNull { PARAMETER_NAME_REGEX.find(it)?.groupValues?.get(1) }
            }
        val localSet = locals.toSet()
        return IDENTIFIER_REGEX.findAll(bare)
            .filterNot { m ->
                val before = bare.getOrNull(m.range.first - 1)
                var next = m.range.last + 1
                while (next < bare.length && bare[next].isWhitespace()) next++
                before == '.' || (bare.getOrNull(next) == ':' && (before == '{' || before == ','))
            }
            .map { it.value }.filterNot { it in localSet }.toSet()
    }

    private fun bracketDepths(bundle: String): IntArray {
        val depths = IntArray(bundle.length)
        var depth = 0
        var last = ' '
        var i = 0
        while (i < bundle.length) {
            depths[i] = depth
            val c = bundle[i]
            when {
                c == '"' || c == '\'' || c == '`' -> {
                    i = skipQuoted(bundle, i, depths, depth)
                    last = c
                }
                c == '/' && (last in REGEX_PRECEDERS || bundle.startsWith("return", i - 6)) -> {
                    i = skipRegex(bundle, i, depths, depth)
                    last = c
                }
                else -> {
                    if (c == '(' || c == '[' || c == '{') depth++
                    if (c == ')' || c == ']' || c == '}') depth--
                    if (!c.isWhitespace()) last = c
                }
            }
            i++
        }
        return depths
    }

    private const val REGEX_PRECEDERS = "(,=:[!&|?{};+-*%~^<> "

    private fun skipQuoted(bundle: String, start: Int, depths: IntArray, depth: Int): Int {
        var i = start + 1
        while (i < bundle.length && bundle[i] != bundle[start]) {
            if (bundle[i] == '\\') i++
            if (i < bundle.length) depths[i] = depth
            i++
        }
        if (i < bundle.length) depths[i] = depth
        return i
    }

    private fun skipRegex(bundle: String, start: Int, depths: IntArray, depth: Int): Int {
        var i = start + 1
        var inClass = false
        while (i < bundle.length) {
            depths[i] = depth
            when (bundle[i]) {
                '\\' -> i++
                '[' -> inClass = true
                ']' -> inClass = false
                '/' -> if (!inClass) return i
            }
            i++
        }
        return i
    }

    // The rotation IIFE `(function(..){..})(table, <checksum>)`, or null if the table has none.
    private fun iifeOrNull(bundle: String, table: String): String? {
        val tag = ")($table,"
        val tagIndex = bundle.indexOf(tag).takeIf { it >= 0 } ?: return null
        val close = bundle.indexOf(')', tagIndex + tag.length).takeIf { it >= 0 } ?: return null
        val start = bundle.lastIndexOf("(function(", tagIndex).takeIf { it >= 0 } ?: return null
        return bundle.substring(start, close + 1)
    }

    private fun functionAt(bundle: String, start: Int): String = functionAtOrNull(bundle, start) ?: throw IOException(READER_CHANGED)

    private fun functionAtOrNull(bundle: String, start: Int): String? {
        if (start < 0) return null
        var depth = 0
        var quote = ' '
        var inString = false
        var i = bundle.indexOf('{', start)
        while (i in bundle.indices) {
            val c = bundle[i]
            when {
                inString -> when (c) {
                    '\\' -> i++
                    quote -> inString = false
                }
                c == '"' || c == '\'' || c == '`' -> {
                    inString = true
                    quote = c
                }
                c == '{' -> depth++
                c == '}' -> if (--depth == 0) return bundle.substring(start, i + 1)
            }
            i++
        }
        return null
    }
}
