package eu.kanade.tachiyomi.extension.es.catharsisworld

import app.cash.quickjs.QuickJs
import eu.kanade.tachiyomi.multisrc.catharsis.READER_CHANGED
import eu.kanade.tachiyomi.multisrc.catharsis.ReaderSigner
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.decodeHex
import keiyoushi.utils.hmacSha256
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import keiyoushi.utils.toJsonString
import kotlinx.serialization.Serializable
import org.jsoup.nodes.Document
import java.io.IOException
import kotlin.io.encoding.Base64

// The chapter loader's field name, cut from the signer's secret
internal val ReaderSigner.loaderField get() = "_" + secret.substring(0, 7)

// base64url of a 12-byte IV and the AES-GCM ciphertext
internal fun ReaderSigner.decryptLoader(blob: String): String {
    val bytes = Base64.UrlSafe.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(blob)
    val key = "$secret:h".sha256()
    return bytes.copyOfRange(IV_SIZE, bytes.size).aesDecrypt(aesGcm(key, bytes.copyOf(IV_SIZE))).decodeToString()
}

private const val IV_SIZE = 12

// A reader build's secret, with the elements of the chapter page it comes from
@Serializable
internal class ReaderBuild(
    private val bundleUrl: String,
    val secret: String,
    private val elements: Map<String, Map<String, String>?>,
) {
    fun fits(bundleUrl: String, document: Document) = this.bundleUrl == bundleUrl &&
        elements.all { (selector, attributes) -> document.attributesOf(selector) == attributes }
}

private fun Document.attributesOf(selector: String): Map<String, String>? = selectFirst(selector)?.attributes()?.associate { it.key to it.value }

// The secret, as the bundle's own function returns it for a chapter page
internal object ReaderSecret {
    fun read(bundleUrl: String, bundle: String, document: Document): ReaderBuild {
        val module = Module(bundle)

        // The module functions that touch WebCrypto
        val secretFns = LinkedHashSet<String>()
        for (m in CRYPTO_REGEX.findAll(bundle)) {
            module.functionEnclosing(m.range.first)?.let { secretFns.add(it) }
        }
        if (secretFns.isEmpty()) throw IOException(READER_CHANGED)

        val provided = setOf("window", "document", "TextEncoder")
        val seen = provided.toMutableSet()

        val script = buildString {
            append(STUBS).append('\n')
            // Their module-level dependencies, string tables and decoders included
            module.definitionsFor(secretFns, seen, this)
            // The rotation of each string table they use, with its loops bounded
            for (name in seen.toList()) {
                if (name !in module.tableFunctions) continue
                iifeOrNull(bundle, name)?.let { append(boundLoops(it)).append(";\n") }
            }
            append("null")
        }

        val elements = mutableMapOf<String, Map<String, String>?>()
        val secret = try {
            QuickJs.create().use { engine ->
                engine.evaluate(script)
                module.withoutParameters(seen).firstNotNullOfOrNull { name ->
                    engine.call(name) { question ->
                        when (question[0]) {
                            "digest" -> question[1].decodeHex().sha256().toHexString().toJsonString()
                            "sign" -> question[2].decodeHex().hmacSha256(question[1].decodeHex()).toHexString().toJsonString()
                            else -> elements.getOrPut(question[1]) { document.attributesOf(question[1]) }.toJsonString()
                        }
                    }.takeIf(HEX_64_REGEX::matches)
                }
            }
        } catch (e: Exception) {
            throw IOException(READER_CHANGED, e)
        }
        return ReaderBuild(bundleUrl, secret ?: throw IOException(READER_CHANGED), elements)
    }

    // What a function returns, called again with each answer it asks for
    private fun QuickJs.call(function: String, answer: (List<String>) -> String): String {
        var script = "__call($function)"
        repeat(MAX_QUESTIONS) {
            val result = evaluate(script) as String
            if (!result.startsWith('?')) return result
            val question = result.drop(1)
            script = "__answers[${question.toJsonString()}]=${answer(question.parseAs<List<String>>())};__call($function)"
        }
        throw IOException(READER_CHANGED)
    }

    private const val MAX_QUESTIONS = 20

    // WebCrypto names, of which a build keeps at least one as a literal
    private val CRYPTO_REGEX = Regex("""\bsubtle\b|\bcrypto\b|\bdigest\b|\bimportKey\b|"SHA-256"""")
    private val HEX_64_REGEX = Regex("""[0-9a-f]{64}""")
    private val FOREVER_FOR_REGEX = Regex("""for\s*\(\s*;\s*;\s*\)""")
    private val FOREVER_WHILE_REGEX = Regex("""while\s*\(\s*(?:!!\[\]|!0|true)\s*\)""")

    // `for(;;)` and `while(true)` capped far above one rotation of the table
    private fun boundLoops(src: String): String = src
        .replace(FOREVER_FOR_REGEX, "for(var __rc=0;__rc<1000000;__rc++)")
        .replace(FOREVER_WHILE_REGEX, "for(var __rc2=0;__rc2<1000000;__rc2++)")

    // The page and WebCrypto, which QuickJS lacks: the source answers for both
    private val STUBS = """
        var __answers={},__question;
        function __ask(){
            var question=JSON.stringify(Array.from(arguments));
            if(question in __answers)return __answers[question];
            __question=question;
            throw new Error(question);
        }
        function __call(f){
            __question="";
            var result;
            try{result=f();}catch(e){}
            return __question?"?"+__question:String(result);
        }
        function __hex(data){return Array.from(new Uint8Array(data),function(b){return b.toString(16).padStart(2,"0");}).join("");}
        function __bytes(hex){return new Uint8Array(hex.match(/../g).map(function(b){return parseInt(b,16);})).buffer;}
        function __element(selector){
            var attributes=__ask("element",selector);
            return attributes&&{content:attributes.content,getAttribute:function(name){return name in attributes?attributes[name]:null;}};
        }
        function TextEncoder(){} TextEncoder.prototype.encode=function(s){return Uint8Array.from(unescape(encodeURIComponent(s)),function(c){return c.charCodeAt(0);});};
        var window={crypto:{subtle:{
            digest:function(algorithm,data){return __bytes(__ask("digest",__hex(data)));},
            importKey:function(format,key){return key;},
            sign:function(algorithm,key,data){return __bytes(__ask("sign",__hex(key),__hex(data)));}}}};
        var document={createElement:function(){return {};},documentElement:{},
            getElementById:function(id){return __element("#"+id);},
            querySelector:__element};
    """.trimIndent()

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

        fun withoutParameters(names: Set<String>) = names.filter { name ->
            name !in tableFunctions && functions[name]?.let { bundle.startsWith("()", it + FUNCTION_KEYWORD.length + name.length) } == true
        }

        // The module-level definitions [idents] need, dependencies first
        fun definitionsFor(idents: Set<String>, seen: MutableSet<String>, sb: StringBuilder) {
            fun define(identifier: String) {
                if (!seen.add(identifier)) return
                val function = functions[identifier]
                if (function != null) {
                    val source = functionAt(bundle, function)
                    freeIdentifiers(source).forEach(::define)
                    sb.append(source.withoutAsync()).append(";\n")
                    return
                }
                val declaration = declarationValue(identifier) ?: return
                if (assignmentCount(identifier) > 1) {
                    sb.append("var ").append(identifier).append(";\n")
                } else {
                    val source = declarationAt(identifier, declaration)
                    freeIdentifiers(source).forEach(::define)
                    sb.append(source.withoutAsync()).append(";\n")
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

    private val ASYNC_REGEX = Regex("""($STRING_REGEX)|(?<![\w$.])(?:async|await)(?![\w$]|\s*:)""")

    // Mihon's QuickJS never resumes an await, and every answer is there at once
    private fun String.withoutAsync() = replace(ASYNC_REGEX) { it.groupValues[1] }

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
