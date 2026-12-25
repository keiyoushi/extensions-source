package keiyoushi.lint.detectors

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.LintFix
import com.android.tools.lint.detector.api.SourceCodeScanner
import com.intellij.psi.PsiMethod
import keiyoushi.lint.inClass
import keiyoushi.lint.issue
import keiyoushi.lint.loc
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UElement
import org.jetbrains.uast.UImportStatement
import org.jetbrains.uast.UQualifiedReferenceExpression

/** Only lists APIs whose replacement is on every extension's classpath: the Kotlin stdlib, Okio or `core`. */
class JavaApiDetector :
    Detector(),
    SourceCodeScanner {

    // The libs' few Java files can't use the replacements
    private val JavaContext.isKotlinFile get() = file.extension == "kt"

    private fun JavaContext.reportCall(node: UCallExpression, message: String, fix: LintFix? = null) = report(JAVA_API, node, loc(node), message, fix)

    override fun getApplicableUastTypes(): List<Class<out UElement>> = listOf(UImportStatement::class.java)

    override fun createUastHandler(context: JavaContext): UElementHandler = object : UElementHandler() {
        override fun visitImportStatement(node: UImportStatement) {
            val name = (node.sourcePsi as? KtImportDirective)?.importedFqName?.asString() ?: return
            context.report(JAVA_API, node, context.getLocation(node), IMPORTS[name] ?: return)
        }
    }

    override fun getApplicableConstructorTypes(): List<String> = CONSTRUCTORS.keys.toList()

    override fun visitConstructor(context: JavaContext, node: UCallExpression, constructor: PsiMethod) {
        if (!context.isKotlinFile) return
        // `ByteArrayInputStream(bytes, offset, length)` and readers with a buffer size are left alone
        if (constructor.inClass("java.io.ByteArrayInputStream", "java.io.BufferedReader") && node.valueArgumentCount != 1) return
        // `Date(millis)` can feed a `SimpleDateFormat`
        if (constructor.inClass("java.util.Date") && node.valueArgumentCount != 0) return
        context.reportCall(node, CONSTRUCTORS[constructor.containingClass?.qualifiedName] ?: return)
    }

    // Lint visits a call once per matching entry, and `Int` and `Long` share names
    override fun getApplicableMethodNames(): List<String> = (
        STATIC_CALLS.values.flatMap { it.names } + TIMEOUTS + UNIT_CONVERSIONS +
            listOf("lowercase", "uppercase", "titlecase", "removeIf", "getOrDefault", "putIfAbsent", "currentTimeMillis", "getInstance", "now")
        ).distinct()

    override fun visitMethodCall(context: JavaContext, node: UCallExpression, method: PsiMethod) {
        if (!context.isKotlinFile) return
        val owner = method.containingClass?.qualifiedName ?: return
        val name = method.name

        // Members of Kotlin's own types can resolve to the boxed Java class, but never to its static methods
        val static = STATIC_CALLS[owner]
        if (static != null && name in static.names && context.evaluator.isStatic(method)) {
            context.reportCall(node, static.message)
            return
        }

        when (name) {
            "lowercase", "uppercase", "titlecase" -> if (owner.startsWith("kotlin.text.") &&
                node.valueArguments.singleOrNull()?.sourcePsi?.text in ROOT_CASING_LOCALES
            ) {
                context.reportCall(
                    node,
                    "`$name()` already ignores the device's locale",
                    LintFix.create().replace().range(context.loc(node)).all().with("$name()").build(),
                )
            }

            "removeIf" -> if (owner == "java.util.Collection") context.reportCall(node, "Use `removeAll { }`")

            // The concurrent maps' own versions are atomic
            "getOrDefault" -> if (owner in MAPS) context.reportCall(node, "Use `map[key] ?: default`")

            "putIfAbsent" -> if (owner in MAPS) context.reportCall(node, "Use `getOrPut(key) { value }`")

            "currentTimeMillis" -> if (owner == "java.lang.System") context.reportCall(node, CLOCK)

            "getInstance" -> if (owner == "java.util.Calendar" && node.selectedMember() == "getTimeInMillis") context.reportCall(node, CLOCK)

            // A `java.time.Instant` handed to a `DateTimeFormatter` is fine
            "now" -> if (owner == "java.time.Instant" && node.selectedMember() in EPOCH_MEMBERS) {
                context.reportCall(node, "Use `kotlin.time.Clock.System.now()` with `epochSeconds` or `toEpochMilliseconds()`")
            }

            in TIMEOUTS -> if (owner in OKHTTP_BUILDERS &&
                method.parameterList.parameters.any { it.type.canonicalText == TIME_UNIT }
            ) {
                context.reportCall(node, "Pass a `kotlin.time.Duration`: `$name(30.seconds)`")
            }

            in UNIT_CONVERSIONS -> if (owner == TIME_UNIT) {
                context.reportCall(node, "Use `kotlin.time.Duration`: `2.hours.inWholeMilliseconds`")
            }
        }
    }

    /** `getEpochSecond` for `Instant.now().epochSecond`. */
    private fun UCallExpression.selectedMember(): String? {
        val call = uastParent as? UQualifiedReferenceExpression ?: return null
        return (call.uastParent as? UQualifiedReferenceExpression)?.takeIf { it.receiver.sourcePsi == call.sourcePsi }?.resolvedName
    }

    private class StaticCalls(val message: String, vararg names: String) {
        val names = names.toSet()
    }

    companion object {
        private const val TIME_UNIT = "java.util.concurrent.TimeUnit"
        private const val BASE64 = "Use `kotlin.io.encoding.Base64`. Plain `Base64` rejects unpadded input and line breaks; to decode those too, use " +
            "`Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)`, or `Base64.UrlSafe` with that padding for the URL-safe alphabet"
        private const val UUID = "Use `kotlin.uuid.Uuid`"
        private const val CLOCK = "Use `kotlin.time` (`Clock.System.now()`, `Duration`) instead of millisecond arithmetic"
        private const val ATOMIC = "Use `kotlin.concurrent.atomics`"
        private const val KOTLIN_COLLECTION = "Remove the import; `kotlin.collections` already provides this class"

        private val IMPORTS = mapOf(
            "android.util.Base64" to BASE64,
            "java.util.Base64" to BASE64,
            "android.util.Base64InputStream" to "Decode `source.readByteArray()` with `kotlin.io.encoding.Base64`; its `decodingWith` stream can lose the last byte in Kotlin 2.5.0 and older",
            "java.nio.charset.StandardCharsets" to "Use `encodeToByteArray()`/`decodeToString()` for UTF-8, or `Charsets`",
            "java.time.Duration" to "Use `kotlin.time.Duration`",
            "java.util.ArrayDeque" to KOTLIN_COLLECTION,
            "java.util.ArrayList" to KOTLIN_COLLECTION,
            "java.util.HashMap" to KOTLIN_COLLECTION,
            "java.util.HashSet" to KOTLIN_COLLECTION,
            "java.util.LinkedHashMap" to KOTLIN_COLLECTION,
            "java.util.LinkedHashSet" to KOTLIN_COLLECTION,
            "java.util.concurrent.atomic.AtomicBoolean" to ATOMIC,
            "java.util.concurrent.atomic.AtomicInteger" to ATOMIC,
            "java.util.concurrent.atomic.AtomicLong" to ATOMIC,
            "java.util.concurrent.atomic.AtomicReference" to ATOMIC,
        )

        private val CONSTRUCTORS = mapOf(
            "java.io.ByteArrayInputStream" to "Use `bytes.inputStream()`",
            "java.io.InputStreamReader" to "Use `stream.reader()`",
            "java.io.StringReader" to "Use `string.reader()`",
            "java.io.BufferedReader" to "Use `bufferedReader()`",
            "java.io.ByteArrayOutputStream" to "Use an Okio `Buffer`; `Bitmap.compress` can write to its `outputStream()`",
            "java.lang.Thread" to "Use `kotlin.concurrent.thread { }`",
            "java.util.Date" to CLOCK,
            "java.util.UUID" to UUID,
            "java.util.zip.GZIPInputStream" to "Use Okio: `source.gzip().buffer()`",
            "java.util.zip.GZIPOutputStream" to "Use Okio: `sink.gzip().buffer()`",
        )

        // Methods without a Kotlin equivalent (`Math.addExact`, `UUID.nameUUIDFromBytes`) are left out
        private val STATIC_CALLS = mapOf(
            "java.lang.Math" to StaticCalls(
                "Use `kotlin.math`, `minOf`/`maxOf`, or `mod()`/`floorDiv()`",
                "abs", "min", "max", "pow", "sqrt", "cbrt", "exp", "log", "log10", "floor", "ceil", "round", "rint", "signum", "hypot",
                "sin", "cos", "tan", "asin", "acos", "atan", "atan2", "floorMod", "floorDiv",
            ),
            "java.lang.Integer" to StaticCalls(
                "Use the `Int` functions: `toInt()`, `toString(radix)`, `rotateLeft()`, `countLeadingZeroBits()`, or `toUInt()` for unsigned math",
                "parseInt", "valueOf", "toString", "toHexString", "toBinaryString", "compare", "rotateLeft", "rotateRight",
                "numberOfLeadingZeros", "numberOfTrailingZeros", "bitCount",
                "remainderUnsigned", "divideUnsigned", "compareUnsigned", "parseUnsignedInt", "toUnsignedString", "toUnsignedLong",
            ),
            "java.lang.Long" to StaticCalls(
                "Use the `Long` functions: `toLong()`, `toString(radix)`, `rotateLeft()`, `countLeadingZeroBits()`, or `toULong()` for unsigned math",
                "parseLong", "valueOf", "toString", "toHexString", "toBinaryString", "compare", "rotateLeft", "rotateRight",
                "numberOfLeadingZeros", "numberOfTrailingZeros", "bitCount",
                "remainderUnsigned", "divideUnsigned", "compareUnsigned", "parseUnsignedLong", "toUnsignedString",
            ),
            "java.lang.Character" to StaticCalls(
                "Use the `Char` functions: `digitToInt()`, `isDigit()`, `isLetterOrDigit()`, `isHighSurrogate()`",
                "getNumericValue", "digit", "isDigit", "isLetter", "isLetterOrDigit", "isWhitespace", "isUpperCase", "isLowerCase",
                "toUpperCase", "toLowerCase", "isHighSurrogate", "isLowSurrogate", "isSurrogate",
            ),
            "java.lang.System" to StaticCalls("Use `source.copyInto(destination, destinationOffset, startIndex, endIndex)`", "arraycopy"),
            "java.nio.charset.Charset" to StaticCalls("Use `charset(\"...\")`, or `Charsets` for the standard ones", "forName"),
            "java.nio.ByteBuffer" to StaticCalls(
                "Use the `ByteArray` helpers from `keiyoushi.utils` (`readIntBigEndian`, `writeLongLittleEndian`), or an Okio `Buffer` to read in order",
                "wrap",
                "allocate",
            ),
            "java.util.UUID" to StaticCalls(UUID, "randomUUID", "fromString"),
        )

        private val ROOT_CASING_LOCALES = setOf("Locale.ROOT", "Locale.US", "Locale.ENGLISH")
        private val MAPS = setOf("java.util.Map", "java.util.HashMap", "java.util.LinkedHashMap")
        private val EPOCH_MEMBERS = setOf("getEpochSecond", "toEpochMilli")
        private val UNIT_CONVERSIONS = listOf("toNanos", "toMicros", "toMillis", "toSeconds", "toMinutes", "toHours", "toDays")
        private val OKHTTP_BUILDERS = setOf("okhttp3.OkHttpClient.Builder", "okhttp3.CacheControl.Builder")
        private val TIMEOUTS = listOf("callTimeout", "connectTimeout", "readTimeout", "writeTimeout", "pingInterval", "maxAge", "maxStale", "minFresh")

        val JAVA_API = issue<JavaApiDetector>(
            "KeiJavaApi",
            "Java or Android API with a Kotlin equivalent",
            """
            Use the Kotlin stdlib where it has an equivalent: `kotlin.io.encoding.Base64`, `kotlin.time`, `kotlin.math`, \
            `kotlin.uuid.Uuid`, `Charsets`, `copyInto`, and the functions of `Int`, `Long` and `Char`; or an Okio `Buffer` for byte streams. \
            APIs without one, such as `DateTimeFormatter`, `IOException` or `Bitmap`, are fine.
            """,
        )

        val ISSUES = listOf(JAVA_API)
    }
}
