package keiyoushi.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest.java
import com.android.tools.lint.checks.infrastructure.LintDetectorTest.kotlin
import com.android.tools.lint.checks.infrastructure.LintDetectorTest.source
import com.android.tools.lint.checks.infrastructure.TestFile
import com.android.tools.lint.checks.infrastructure.TestLintResult
import com.android.tools.lint.checks.infrastructure.TestLintTask.lint
import com.android.tools.lint.checks.infrastructure.TestMode
import com.android.tools.lint.detector.api.Issue
import keiyoushi.lint.detectors.ContentDetector
import keiyoushi.lint.detectors.DateTimeDetector
import keiyoushi.lint.detectors.FlowDetector
import keiyoushi.lint.detectors.JavaApiDetector
import keiyoushi.lint.detectors.JsonDetector
import keiyoushi.lint.detectors.JsoupDetector
import keiyoushi.lint.detectors.KotlinIdiomDetector
import keiyoushi.lint.detectors.NetworkDetector
import keiyoushi.lint.detectors.SourceDetector
import org.junit.Test

class DetectorsTest {

    private fun check(issue: Issue, code: String, vararg extra: TestFile): TestLintResult = lint()
        .files(*Stubs.all, *extra, kotlin("src/test/pkg/Test.kt", code).indented())
        .issues(issue)
        .allowMissingSdk()
        // Sources are ktlint-formatted, so the whitespace and parenthesis variants don't occur
        .skipTestModes(
            TestMode.SUPPRESSIBLE,
            TestMode.TYPE_ALIAS,
            TestMode.IMPORT_ALIAS,
            TestMode.FULLY_QUALIFIED,
            TestMode.WHITESPACE,
            TestMode.PARENTHESIZED,
            TestMode.BODY_REMOVAL,
            TestMode.IF_TO_WHEN,
        )
        .run()

    private fun TestLintResult.count(n: Int) = expectWarningCount(n)

    // region Network

    @Test
    fun newCall() {
        check(
            NetworkDetector.NEW_CALL,
            """
            package test.pkg
            import okhttp3.*
            suspend fun f(client: OkHttpClient) = client.newCall(Request.Builder().build()).execute()
            fun blocking(client: OkHttpClient) = client.newCall(Request.Builder().build()).execute()
            suspend fun fireAndForget(client: OkHttpClient) = client.newCall(Request.Builder().build()).enqueue(Any())
            """,
        ).count(1)
    }

    @Test
    fun toast() {
        check(
            NetworkDetector.TOAST,
            """
            package test.pkg
            import android.content.Context
            import android.widget.Toast
            class Pref { fun setOnPreferenceChangeListener(l: () -> Boolean) {} }
            fun parse(context: Context) { Toast.makeText(context, "x", Toast.LENGTH_SHORT).show() }
            fun prefs(context: Context, p: Pref) = p.setOnPreferenceChangeListener {
                Toast.makeText(context, "Restart the app", Toast.LENGTH_SHORT).show()
                true
            }
            """,
        ).count(1)
    }

    @Test
    fun errorsForHardRules() {
        lint()
            .files(
                *Stubs.all,
                kotlin(
                    "src/test/pkg/Test.kt",
                    """
                    package test.pkg
                    import android.content.Context
                    import kotlinx.serialization.json.Json
                    import uy.kohesive.injekt.injectLazy
                    class A(context: Context) {
                        private val json: Json by injectLazy()
                        private val prefs = context.getSharedPreferences("source_1", 0)
                        private val key = "show_nsfw_source"
                    }
                    """,
                ).indented(),
            )
            .issues(JsonDetector.LOCAL_JSON, KotlinIdiomDetector.SHARED_PREFERENCES, ContentDetector.APP_PREFERENCE)
            .allowMissingSdk()
            .skipTestModes(TestMode.SUPPRESSIBLE, TestMode.TYPE_ALIAS, TestMode.IMPORT_ALIAS, TestMode.FULLY_QUALIFIED, TestMode.WHITESPACE, TestMode.PARENTHESIZED)
            .run()
            .expectErrorCount(3)
    }

    @Test
    fun manualReferer() {
        check(
            NetworkDetector.MANUAL_REFERER,
            """
            package test.pkg
            import okhttp3.*
            fun f() = Request.Builder().header("Referer", "https://a/").header("Accept", "x").build()
            """,
        ).count(1)
    }

    @Test
    fun defaultRefererInConfigureHeaders() {
        check(
            NetworkDetector.DEFAULT_REFERER,
            """
            package test.pkg
            import okhttp3.*
            fun Headers.Builder.configureHeaders(baseUrl: String) = set("Referer", "${'$'}baseUrl/").set("X-Api", "1")
                .set("Referer", "${'$'}baseUrl/catalogo")
                .set("Referer", "https://m.example.com")
                .set("Origin", "https://www.example.com")
            """,
        ).count(1)
    }

    @Test
    fun headerAdd() {
        check(
            NetworkDetector.HEADER_ADD,
            """
            package test.pkg
            import okhttp3.*
            fun f(b: Headers.Builder) = b.add("Accept", "application/json").add("X-Custom", "1").set("Authorization", "x")
            fun g() = Request.Builder().addHeader("User-Agent", "x").header("Referer", "y")
            """,
        ).count(2)
            .expectFixDiffs(
                """
                Fix for src/test/pkg/Test.kt line 3: Replace with set:
                @@ -3 +3 @@
                -fun f(b: Headers.Builder) = b.add("Accept", "application/json").add("X-Custom", "1").set("Authorization", "x")
                +fun f(b: Headers.Builder) = b.set("Accept", "application/json").add("X-Custom", "1").set("Authorization", "x")
                Fix for src/test/pkg/Test.kt line 4: Replace with header:
                @@ -4 +4 @@
                -fun g() = Request.Builder().addHeader("User-Agent", "x").header("Referer", "y")
                +fun g() = Request.Builder().header("User-Agent", "x").header("Referer", "y")
                """,
            )
    }

    @Test
    fun browserManagedHeader() {
        check(
            NetworkDetector.BROWSER_HEADER,
            """
            package test.pkg
            import okhttp3.*
            fun f(b: Headers.Builder) = b.set("Sec-Fetch-Mode", "cors").set("Accept-Language", "en").removeAll("Cache-Control").set("Accept", "*/*")
            """,
        ).count(3)
    }

    @Test
    fun headersNewBuilder() {
        check(
            NetworkDetector.HEADERS_NEW_BUILDER,
            """
            package test.pkg
            import eu.kanade.tachiyomi.source.online.HttpSource
            abstract class S : HttpSource() {
                private val api get() = headers.newBuilder().build()
                private val ok get() = headersBuilder().build()
            }
            """,
        ).count(1)
    }

    @Test
    fun bodyStringOutsideInterceptor() {
        check(
            NetworkDetector.BODY_STRING,
            """
            package test.pkg
            import okhttp3.*
            fun <T> String.parseAs(): T = TODO()
            fun parse(response: Response): Int = response.body.string().parseAs()
            fun raw(response: Response) = Regex("x").find(response.body.string())
            fun doc(response: Response) = org.jsoup.Jsoup.parse(response.body.string())
            fun fragment(response: Response) = org.jsoup.Jsoup.parseBodyFragment(response.body.string())
            val sam = Interceptor { chain -> chain.proceed(chain.request()).also { it.body.string().parseAs<Int>() } }
            class I : Interceptor {
                override fun intercept(chain: Interceptor.Chain): Response {
                    val r = chain.proceed(chain.request())
                    r.body.string()
                    return r
                }
            }
            fun OkHttpClientBuilderLike.x() = addInterceptor { chain -> chain.proceed(chain.request()).also { it.body.string() } }
            interface OkHttpClientBuilderLike { fun addInterceptor(i: Interceptor): OkHttpClientBuilderLike }
            """,
        ).count(2)
    }

    @Test
    fun httpUrlToString() {
        check(
            NetworkDetector.HTTP_URL_TO_STRING,
            """
            package test.pkg
            import okhttp3.*
            import keiyoushi.network.get
            suspend fun f(client: OkHttpClient, url: HttpUrl) {
                client.get(url.toString())
                client.get(url)
            }
            """,
        ).count(1)
    }

    @Test
    fun hardcodedUserAgent() {
        check(
            NetworkDetector.HARDCODED_USER_AGENT,
            """
            package test.pkg
            const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
            fun ua(version: String) = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${'$'}version.0.0.0 Safari/537.36"
            """,
        ).count(1)
    }

    // endregion

    // region JSON

    @Test
    fun dataClassDto() {
        check(
            JsonDetector.DATA_CLASS_DTO,
            """
            package test.pkg
            import kotlinx.serialization.Serializable
            /** Paginated data from the API */
            @Serializable data class A(val id: Int)
            @Serializable class B(val id: Int)
            data class C(val id: Int)
            """,
        ).count(1)
            .expectFixDiffs(
                """
                Fix for src/test/pkg/Test.kt line 4: Delete:
                @@ -4 +4 @@
                -@Serializable data class A(val id: Int)
                +@Serializable class A(val id: Int)
                """,
            )
    }

    @Test
    fun redundantSerialName() {
        check(
            JsonDetector.REDUNDANT_SERIAL_NAME,
            """
            package test.pkg
            import kotlinx.serialization.*
            @Serializable class A(@SerialName("title") val title: String, @SerialName("cover_img") val coverImg: String)
            """,
        ).count(1)
            .expectFixDiffs(
                """
                Fix for src/test/pkg/Test.kt line 3: Delete:
                @@ -3 +3 @@
                -@Serializable class A(@SerialName("title") val title: String, @SerialName("cover_img") val coverImg: String)
                +@Serializable class A(val title: String, @SerialName("cover_img") val coverImg: String)
                """,
            )
    }

    @Test
    fun snakeCaseField() {
        check(
            JsonDetector.SNAKE_CASE_FIELD,
            """
            package test.pkg
            import kotlinx.serialization.*
            @Serializable class A(val manga_id: Int, @SerialName("_count") val count: Int, val title: String) {
                val page_count: Int = 0
                val chapter_count get() = count
                val cover_url by lazy { title }
            }
            """,
        ).count(2)
    }

    @Test
    fun nullDefault() {
        check(
            JsonDetector.NULL_DEFAULT,
            """
            package test.pkg
            import kotlinx.serialization.*
            @Serializable class A(val a: String? = null, val b: String?, val c: Int = 0)
            class NotDto(val a: String? = null)
            """,
        ).count(1)
            .expectFixDiffs("")
    }

    @Test
    fun manualJsonTraversal() {
        check(
            JsonDetector.MANUAL_JSON_TRAVERSAL,
            """
            package test.pkg
            import kotlinx.serialization.json.*
            fun f(e: JsonElement) = e.jsonObject["a"]!!.jsonPrimitive.content
            """,
        ).count(2)
    }

    @Test
    fun decodeFromString() {
        check(
            JsonDetector.DECODE_FROM_STRING,
            """
            package test.pkg
            import kotlinx.serialization.json.*
            fun f(s: String): Int = Json.decodeFromString(s)
            fun g(json: Json, e: JsonElement): Int = json.decodeFromJsonElement(e)
            """,
        ).count(2)
    }

    // endregion

    // region Jsoup

    @Test
    fun selectFirst() {
        check(
            JsoupDetector.SELECT_FIRST,
            """
            package test.pkg
            import org.jsoup.nodes.Element
            fun f(e: Element) = e.select("a").first()
            fun g(e: Element) = e.selectFirst("a")
            """,
        ).count(1)
    }

    @Test
    fun textTrim() {
        check(
            JsoupDetector.TEXT_TRIM,
            """
            package test.pkg
            import org.jsoup.nodes.Element
            fun f(e: Element) = e.text().trim()
            fun g(s: String) = s.trim()
            fun h(e: Element) = e.select("span").text().trim()
            """,
        ).count(1)
            .expectFixDiffs(
                """
                Fix for src/test/pkg/Test.kt line 3: Delete:
                @@ -3 +3 @@
                -fun f(e: Element) = e.text().trim()
                +fun f(e: Element) = e.text()
                """,
            )
    }

    @Test
    fun relativeHref() {
        check(
            JsoupDetector.RELATIVE_HREF,
            """
            package test.pkg
            import org.jsoup.nodes.Element
            fun setUrlWithoutDomain(url: String) {}
            fun f(e: Element) {
                setUrlWithoutDomain(e.attr("href"))
                setUrlWithoutDomain(e.attr("abs:href"))
                keiyoushi.source.model.getUrlWithoutDomain(e.attr("src"))
            }
            """,
        ).count(2)
            .expectFixDiffs(
                """
                Fix for src/test/pkg/Test.kt line 5: Replace with "abs:href":
                @@ -5 +5 @@
                -    setUrlWithoutDomain(e.attr("href"))
                +    setUrlWithoutDomain(e.attr("abs:href"))
                Fix for src/test/pkg/Test.kt line 7: Replace with "abs:src":
                @@ -7 +7 @@
                -    keiyoushi.source.model.getUrlWithoutDomain(e.attr("src"))
                +    keiyoushi.source.model.getUrlWithoutDomain(e.attr("abs:src"))
                """,
            )
    }

    @Test
    fun volatileSelector() {
        check(
            JsoupDetector.VOLATILE_SELECTOR,
            """
            package test.pkg
            import org.jsoup.nodes.Element
            fun f(e: Element) {
                e.select("div.styles_Card__jN8og a")
                e.select("div.css-1x2y3z4")
                e.select("div.card > a.title")
                e.select(".preview-card__title, .main-content__tumba")
                e.select("div.sc-gKsewC > a")
                e.select(".sc-header .sc-button")
            }
            """,
        ).count(3)
    }

    // endregion

    // region Dates

    @Test
    fun simpleDateFormat() {
        check(
            DateTimeDetector.SIMPLE_DATE_FORMAT,
            """
            package test.pkg
            val f = java.text.SimpleDateFormat("yyyy-MM-dd")
            """,
        ).count(1)
    }

    @Test
    fun datePatternLocale() {
        check(
            DateTimeDetector.PATTERN_LOCALE,
            """
            package test.pkg
            import java.time.format.DateTimeFormatter
            import java.util.Locale
            val a = DateTimeFormatter.ofPattern("dd MMM yyyy")
            val b = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)
            val c = DateTimeFormatter.ofPattern("yyyy-MM-dd")
            val d = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
            """,
        ).count(1)
    }

    // endregion

    // region Kotlin idioms

    @Test
    fun regexInFunction() {
        check(
            KotlinIdiomDetector.REGEX_IN_FUNCTION,
            """
            package test.pkg
            private val TOP = Regex("a+")
            class A {
                private val field = Regex("b+")
                private val lazyOne by lazy { Regex("c+") }
                fun f(s: String) = Regex(${"\"\"\""}\d+${"\"\"\""}).find(s)
                fun g(s: String) = "x+".toRegex().find(s)
                fun h(s: String, v: String) = Regex(v).find(s)
                companion object { val C = Regex("d") }
            }
            """,
        ).count(2)
    }

    @Test
    fun regexEscaping() {
        check(
            KotlinIdiomDetector.REGEX_ESCAPING,
            """
            package test.pkg
            val a = Regex("\\d+")
            val b = Regex(${"\"\"\""}\d+${"\"\"\""})
            """,
        ).count(1)
    }

    @Test
    fun filterIsInstanceFirst() {
        check(
            KotlinIdiomDetector.FILTER_IS_INSTANCE,
            """
            package test.pkg
            fun f(l: List<Any>) = l.filterIsInstance<String>().firstOrNull()
            """,
        ).count(1)
    }

    @Test
    fun joinToStringSeparator() {
        check(
            KotlinIdiomDetector.JOIN_TO_STRING_SEPARATOR,
            """
            package test.pkg
            fun f(l: List<String>) = l.joinToString(", ") + l.joinToString(" - ") + l.joinToString()
            """,
        ).count(1)
    }

    @Test
    fun stdlibEncoding() {
        check(
            KotlinIdiomDetector.STDLIB_ENCODING,
            """
            package test.pkg
            fun a(s: String) = s.toByteArray(Charsets.UTF_8)
            fun b(b: ByteArray) = String(b, Charsets.UTF_8)
            fun c(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
            fun d(s: String) = s.encodeToByteArray()
            fun e(b: ByteArray) = b.toString(Charsets.UTF_8)
            fun f(b: ByteArray) = b.toString(Charsets.ISO_8859_1)
            fun g(b: ByteArray) = b.toString(java.nio.charset.Charset.forName("windows-1251"))
            fun h(i: Int) = "%08x".format(i)
            fun i(i: Int) = String.format(java.util.Locale.ROOT, "%08x", i)
            fun j(i: Int) = "%03d".format(i)
            fun k(b: ByteArray) = String(b)
            fun l(b: ByteArray) = String(b, Charsets.ISO_8859_1)
            fun m(c: CharArray) = String(c)
            """,
        ).count(7)
            .expectFixDiffs(
                """
                Fix for src/test/pkg/Test.kt line 2: Replace with encodeToByteArray():
                @@ -2 +2 @@
                -fun a(s: String) = s.toByteArray(Charsets.UTF_8)
                +fun a(s: String) = s.encodeToByteArray()
                Fix for src/test/pkg/Test.kt line 6: Replace with decodeToString():
                @@ -6 +6 @@
                -fun e(b: ByteArray) = b.toString(Charsets.UTF_8)
                +fun e(b: ByteArray) = b.decodeToString()
                """,
            )
    }

    @Test
    fun manualCrypto() {
        check(
            KotlinIdiomDetector.MANUAL_CRYPTO,
            """
            package test.pkg
            fun f() = java.security.MessageDigest.getInstance("MD5")
            """,
        ).count(1)
    }

    @Test
    fun swallowedError() {
        check(
            KotlinIdiomDetector.RUN_CATCHING,
            """
            package test.pkg
            fun f(s: String) = runCatching { s.toInt() }.getOrNull()
            fun h(s: String) = s.toIntOrNull()
            """,
        ).count(1)
        check(
            KotlinIdiomDetector.RUN_CATCHING,
            """
            package test.pkg
            fun g(s: String) {
                try {
                    s.toInt()
                } catch (e: Exception) {
                }
            }
            """,
        ).count(1)
    }

    @Test
    fun pageEmptyUrl() {
        check(
            KotlinIdiomDetector.PAGE_EMPTY_URL,
            """
            package test.pkg
            import keiyoushi.source.model.Page
            val a = Page(0, "", "https://img")
            val b = Page(0, imageUrl = "https://img")
            """,
        ).count(1)
            .expectFixDiffs(
                """
                Fix for src/test/pkg/Test.kt line 3: Replace with Page(0, imageUrl = "https://img"):
                @@ -3 +3 @@
                -val a = Page(0, "", "https://img")
                +val a = Page(0, imageUrl = "https://img")
                """,
            )
    }

    @Test
    fun markdownBullet() {
        check(
            KotlinIdiomDetector.MARKDOWN_BULLET,
            """
            package test.pkg
            import keiyoushi.source.model.SManga
            fun f(m: SManga, l: List<String>) = m.apply { description = buildString { append(l.joinToString("\n") { "• ${'$'}it" }) } }
            fun g(l: List<String>): String { val altTitlesDesc = l.joinToString("\n• "); return altTitlesDesc }
            fun h(l: List<String>) = l.joinToString(" • ")
            fun header(l: List<String>) = l.map { "• ${'$'}it" }
            fun ctor(l: List<String>) = SManga("/m", "t", description = l.joinToString("\n") { "• ${'$'}it" })
            fun ctorOther(l: List<String>) = SManga("/m", l.joinToString { "• ${'$'}it" })
            """,
        ).count(3)
    }

    @Test
    fun httpException() {
        check(
            KotlinIdiomDetector.HTTP_EXCEPTION,
            """
            package test.pkg
            fun f(code: Int): Nothing = throw Exception("HTTP ${'$'}code")
            fun g(): Nothing = throw Exception("Chapter not found")
            """,
        ).count(1)
    }

    @Test
    fun customException() {
        check(
            KotlinIdiomDetector.CUSTOM_EXCEPTION,
            """
            package test.pkg
            class LoginRequired : Exception("Log in")
            class SiteCheck(val siteKey: String) : java.io.IOException("Check failed")
            class NotAnException
            """,
        ).count(1)
    }

    @Test
    fun debugLog() {
        check(
            KotlinIdiomDetector.DEBUG_LOG,
            """
            package test.pkg
            fun f() = android.util.Log.d("T", "x")
            """,
        ).count(1)
    }

    // endregion

    // region Java APIs

    private val okhttpTimeouts = kotlin(
        """
        package okhttp3
        import java.util.concurrent.TimeUnit
        import kotlin.time.Duration
        class CacheControl {
            class Builder {
                fun maxStale(maxStale: Int, timeUnit: TimeUnit): Builder = this
                fun maxStale(maxStale: Duration): Builder = this
            }
        }
        interface Chain { fun withReadTimeout(timeout: Int, unit: TimeUnit): Chain }
        """,
    ).indented()

    @Test
    fun javaApiImports() {
        check(
            JavaApiDetector.JAVA_API,
            """
            package test.pkg
            import android.util.Base64
            import java.nio.charset.StandardCharsets
            import java.time.Duration
            import java.util.ArrayDeque
            import java.util.LinkedHashMap
            import java.util.Locale
            import java.io.IOException
            import java.util.concurrent.ConcurrentHashMap
            import java.time.format.DateTimeFormatter
            import java.util.concurrent.atomic.AtomicInteger
            import kotlin.concurrent.atomics.AtomicInt
            import kotlin.io.encoding.Base64 as KotlinBase64
            """,
            java("package android.util;\npublic class Base64 {}"),
        ).count(6)
    }

    @Test
    fun javaApiCalls() {
        check(
            JavaApiDetector.JAVA_API,
            """
            package test.pkg
            import java.io.ByteArrayInputStream
            import java.io.InputStreamReader
            import java.time.Instant
            import java.util.Locale
            import java.util.concurrent.TimeUnit
            import okhttp3.CacheControl
            fun a(i: Int, n: Int) = Math.floorMod(i, n)
            fun b(i: Int) = Integer.rotateLeft(i, 7)
            fun c(c: Char) = Character.getNumericValue(c)
            fun d(a: ByteArray, b: ByteArray) = System.arraycopy(a, 0, b, 0, a.size)
            fun e(b: ByteArray) = InputStreamReader(ByteArrayInputStream(b))
            fun f() = java.nio.charset.Charset.forName("GBK")
            fun g(l: MutableList<Int>) = l.removeIf { it > 1 }
            fun h() = Instant.now().epochSecond
            fun i() = Instant.now().toEpochMilli()
            fun j() = TimeUnit.HOURS.toMillis(2)
            fun k() = CacheControl.Builder().maxStale(10, TimeUnit.MINUTES)
            fun l(s: String) = s.lowercase(Locale.ROOT)
            fun m() = java.io.ByteArrayOutputStream()
            fun n(s: java.io.InputStream) = java.util.zip.GZIPInputStream(s)
            fun o() = System.currentTimeMillis() - 1000
            fun p() = java.util.Date().time
            fun q() = java.util.Calendar.getInstance().timeInMillis
            fun r(c: Char) = c.titlecase(Locale.ROOT)
            fun s(m: HashMap<String, Int>) = m.getOrDefault("a", 0)
            fun t(m: Map<String, Int>) = m.getOrDefault("a", 0)
            fun u(m: MutableMap<String, Int>) = m.putIfAbsent("a", 0)
            fun v(b: ByteArray) = java.nio.ByteBuffer.wrap(b).getInt(0)
            fun w() = Thread { a(1, 2) }.start()
            """,
            okhttpTimeouts,
        ).count(24)
            .expectFixDiffs(
                """
                Fix for src/test/pkg/Test.kt line 19: Replace with lowercase():
                @@ -19 +19 @@
                -fun l(s: String) = s.lowercase(Locale.ROOT)
                +fun l(s: String) = s.lowercase()
                Fix for src/test/pkg/Test.kt line 25: Replace with titlecase():
                @@ -25 +25 @@
                -fun r(c: Char) = c.titlecase(Locale.ROOT)
                +fun r(c: Char) = c.titlecase()
                """,
            )
    }

    @Test
    fun javaApiUuid() {
        check(
            JavaApiDetector.JAVA_API,
            """
            package test.pkg
            import java.util.UUID
            import java.util.UUID.randomUUID
            import kotlin.uuid.ExperimentalUuidApi
            import kotlin.uuid.Uuid
            class Other { fun randomUUID() = ""; fun fromString(s: String) = s }
            val a = UUID.randomUUID().toString()
            val b = randomUUID().toString()
            val c = UUID.fromString("00000000-0000-0000-0000-000000000000")
            val d = UUID(0L, 0L)
            val e = UUID.nameUUIDFromBytes(ByteArray(1))
            val f = Other().randomUUID() + Other().fromString("")
            @OptIn(ExperimentalUuidApi::class)
            val g = Uuid.random().toString()
            """,
        ).count(4)
    }

    @Test
    fun javaApiWithoutKotlinEquivalent() {
        check(
            JavaApiDetector.JAVA_API,
            """
            package test.pkg
            import java.io.ByteArrayInputStream
            import java.time.Instant
            import java.time.format.DateTimeFormatter
            import java.util.Locale
            import java.util.concurrent.TimeUnit
            import kotlin.math.pow
            import kotlin.time.Duration.Companion.minutes
            import okhttp3.CacheControl
            import okhttp3.Chain
            fun a(i: Int, n: Int) = i.mod(n).toString() + i.compareTo(n) + i.toDouble().pow(n)
            fun b(c: Char) = c.isDigit() || Character.getType(c) == 1
            fun c(a: ByteArray, b: ByteArray) = a.copyInto(b)
            fun d(b: ByteArray) = ByteArrayInputStream(b, 1, 2)
            fun e(f: DateTimeFormatter) = f.format(Instant.now())
            fun f() = CacheControl.Builder().maxStale(10.minutes)
            fun g(chain: Chain) = chain.withReadTimeout(10, TimeUnit.SECONDS)
            fun h(s: String, l: MutableList<Int>) = s.lowercase() + s.lowercase(Locale.forLanguageTag("tr")) + l.removeAll { it > 1 }
            fun i() = Math.addExact(1, 2)
            fun j(l: Long) = java.util.Date(l)
            fun k() = java.util.Calendar.getInstance().apply { add(java.util.Calendar.MONTH, -1) }.timeInMillis
            fun l(m: java.util.concurrent.ConcurrentHashMap<String, Int>) = m.putIfAbsent("a", 0)
            fun m(m: java.util.concurrent.ConcurrentHashMap<String, Int>) = m.getOrDefault("a", 0)
            fun n(c: Char) = c.titlecase(Locale.FRENCH)
            fun o(r: Result<Int>) = r.getOrDefault(0)
            """,
            okhttpTimeouts,
        ).count(0)
    }

    @Test
    fun javaApiInJavaFile() {
        lint()
            .files(java("package test.pkg;\nclass A { long a(int i) { return Integer.rotateLeft(i, 7) + System.currentTimeMillis(); } }"))
            .issues(JavaApiDetector.JAVA_API)
            .allowMissingSdk()
            .run()
            .expectClean()
    }

    // endregion

    // region Source

    @Test
    fun supportsLatestDefault() {
        check(
            SourceDetector.DEFAULT_OVERRIDE,
            """
            package test.pkg
            import keiyoushi.source.KeiSource
            abstract class A : KeiSource() { override val supportsLatest = true }
            abstract class Theme : KeiSource() { override val supportsLatest = false }
            abstract class B : Theme() { override val supportsLatest = true }
            """,
        ).count(1)
            .expectFixDiffs(
                """
                Fix for src/test/pkg/Test.kt line 3: Delete:
                @@ -3 +3 @@
                -abstract class A : KeiSource() { override val supportsLatest = true }
                +abstract class A : KeiSource() {  }
                """,
            )
    }

    @Test
    fun storedBaseUrl() {
        check(
            SourceDetector.STORED_BASE_URL,
            """
            package test.pkg
            import keiyoushi.source.KeiSource
            abstract class A : KeiSource() {
                private val apiUrl = "${'$'}baseUrl/api"
                private val apiHeaders by lazy { headers }
                private val ok get() = "${'$'}baseUrl/api"
                private val okHeaders get() = headersBuilder().build()
                private val constant = "https://cdn.example.com"
                private val apiRoot = run { "${'$'}baseUrl/api" }
                private val helper = Helper { baseUrl }
                private val interceptor = okhttp3.Interceptor { chain -> chain.proceed(chain.request()).also { println(baseUrl) } }
                private val urlOf: (String) -> String = { slug -> "${'$'}baseUrl/${'$'}slug" }
                private val headersBuilderCopy get() = headersBuilder()
                private val config = Config("https://a.com")
                private val api = config.baseUrl
                private val cdn = with(config) { baseUrl }
                private val own = this.baseUrl
                companion object { const val X = "y" }
            }
            class Helper(val baseUrl: () -> String)
            class Config(val baseUrl: String)
            """,
            source("build.gradle.kts", "keiyoushi { source { baseUrl { mirrors(\"https://a.com\", \"https://b.com\") } } }"),
        ).count(4)
        check(
            SourceDetector.STORED_BASE_URL,
            """
            package test.pkg
            import keiyoushi.source.KeiSource
            abstract class A : KeiSource() {
                private val apiUrl = "${'$'}baseUrl/api"
            }
            """,
            source("build.gradle.kts", "keiyoushi { source { baseUrl = \"https://a.com\" } }"),
        ).count(0)
    }

    @Test
    fun mandatoryFallback() {
        check(
            SourceDetector.MANDATORY_FALLBACK,
            """
            package test.pkg
            import keiyoushi.source.model.*
            fun f(t: String?, n: String?) {
                SManga.create().apply {
                    title = t ?: ""
                    url = t.orEmpty()
                    thumbnailUrl = t ?: ""
                }
                SChapter.create().apply {
                    name = n ?: "Unknown"
                    url = n!!
                }
                SManga(url = t.orEmpty(), title = t ?: "", thumbnailUrl = t ?: "")
                SChapter(n!!, n ?: "")
                SChapter(name = n!!, url = n!!)
            }
            """,
        ).count(6)
    }

    @Test
    fun impossibleFlagsAndEmptyChapters() {
        check(
            SourceDetector.IMPOSSIBLE_FLAGS,
            """
            package test.pkg
            fun getMangaUpdate(fetchDetails: Boolean, fetchChapters: Boolean): Int {
                if (!fetchDetails && !fetchChapters) return 0
                return 1
            }
            """,
        ).count(1)
        check(
            SourceDetector.EMPTY_CHAPTERS,
            """
            package test.pkg
            fun getMangaUpdate(fetchChapters: Boolean, chapters: List<String>): List<String> {
                val a = if (fetchChapters) listOf("x") else emptyList()
                val b = if (fetchChapters) listOf("x") else chapters
                return a + b
            }
            """,
        ).count(1)
    }

    @Test
    fun chapterSort() {
        check(
            SourceDetector.CHAPTER_SORT,
            """
            package test.pkg
            import keiyoushi.source.model.SChapter
            fun f(l: List<SChapter>) = l.sortedByDescending { it.chapterNumber }
            """,
        ).count(1)
    }

    @Test
    fun urlWithoutDomain() {
        check(
            SourceDetector.URL_WITHOUT_DOMAIN,
            """
            package test.pkg
            import keiyoushi.source.model.getUrlWithoutDomain
            fun getUrlWithoutDomain(a: String, b: String) = a + b
            fun f(href: String) = getUrlWithoutDomain(href)
            fun g(href: String) = getUrlWithoutDomain(href, "")
            """,
        ).count(1)
    }

    @Test
    fun modelCreate() {
        check(
            SourceDetector.MODEL_CREATE,
            """
            package test.pkg
            import keiyoushi.source.model.*
            fun f(s: String) {
                SManga.create().apply { url = s }
                SChapter.create().apply { name = s }
                SManga(url = s, title = s)
                eu.kanade.tachiyomi.source.model.SManga.create()
            }
            """,
        ).count(2)
    }

    // endregion

    // region Flow

    private val sourceHeader = """
        package test.pkg
        import keiyoushi.source.model.*
        import keiyoushi.network.get
        import keiyoushi.source.KeiSource
        import okhttp3.HttpUrl
    """.trimIndent()

    @Test
    fun urlLookupNotInitialized() {
        check(
            FlowDetector.INITIALIZED,
            sourceHeader + """

            abstract class A : KeiSource() {
                private fun parseDetails(s: String): SManga = TODO()
                override suspend fun getMangaByUrl(url: HttpUrl): SManga? = parseDetails("x")
            }
            abstract class B : KeiSource() {
                private fun parseDetails(s: String): SManga = TODO()
                override suspend fun getMangaByUrl(url: HttpUrl): SManga? = parseDetails("x").apply { initialized = true }
            }
            abstract class C : KeiSource() {
                private fun parseDetails(s: String): SManga = SManga.create().apply { initialized = true }
                override suspend fun getMangaByUrl(url: HttpUrl): SManga? = parseDetails("x")
            }
            class Dto(val title: String) {
                fun toSManga(): SManga = SManga.create().apply { initialized = true }
            }
            abstract class D : KeiSource() {
                private fun mangaDetails(s: String): SManga = Dto(s).toSManga()
                override suspend fun getMangaByUrl(url: HttpUrl): SManga? = mangaDetails("x")
            }
            class PlainDto(val title: String) {
                fun toSManga(): SManga = TODO()
            }
            abstract class E : KeiSource() {
                private fun mangaDetails(s: String): SManga = PlainDto(s).toSManga()
                override suspend fun getMangaByUrl(url: HttpUrl): SManga? = mangaDetails("x")
            }
            abstract class S : KeiSource() {
                private suspend fun build(s: String): SManga = SManga.create().apply { initialized = true }
                private suspend fun mangaDetails(s: String): SManga = build(s)
                override suspend fun getMangaByUrl(url: HttpUrl): SManga? = mangaDetails("x")
            }
            abstract class F : KeiSource() {
                private var initialized = false
                private fun ensure() { if (initialized) return; initialized = true }
                private fun mangaDetails(s: String): SManga { ensure(); return PlainDto(s).toSManga() }
                override suspend fun getMangaByUrl(url: HttpUrl): SManga? = mangaDetails("x")
            }
            abstract class G : KeiSource() {
                // Left uninitialized until the details load
                private fun build(s: String): SManga = TODO()
                private fun mangaDetails(s: String): SManga = build(s)
                override suspend fun getMangaByUrl(url: HttpUrl): SManga? = mangaDetails("x")
            }
            """,
        ).count(4)
    }

    @Test
    fun singleMangaByUrl() {
        check(
            FlowDetector.SINGLE_MANGA_BY_URL,
            sourceHeader + """

            abstract class A : KeiSource() {
                private fun lookup(url: HttpUrl): SManga = TODO()
                override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage = MangasPage(listOf(lookup(url)), false)
            }
            """,
        ).count(1)
    }

    @Test
    fun requestPerItemAndListingRules() {
        check(
            FlowDetector.REQUEST_PER_ITEM,
            sourceHeader + """

            abstract class A : KeiSource() {
                suspend fun getPopularMangaList(page: Int): MangasPage {
                    val ids = listOf("a", "b")
                    ids.map { client.get("/cover/${'$'}it") }
                    client.get("/list")
                    return MangasPage(emptyList(), false)
                }
            }
            """,
        ).count(1)
        check(
            FlowDetector.CLIENT_SIDE_PAGING,
            sourceHeader + """

            fun getSearchMangaList(all: List<SManga>, page: Int) = MangasPage(all.subList(0, 10), true)
            fun other(all: List<SManga>) = all.subList(0, 1)
            """,
        ).count(1)
        check(
            FlowDetector.RANDOM_LISTING,
            sourceHeader + """

            fun getPopularMangaList(all: List<SManga>) = MangasPage(all.shuffled(), false)
            """,
        ).count(1)
        check(
            FlowDetector.RANDOM_LISTING,
            sourceHeader + """

            abstract class A : KeiSource() {
                suspend fun getPopularMangaList(page: Int) = randomListing(page)
                private fun randomListing(page: Int) = pick(page)
                private fun pick(page: Int) = MangasPage(emptyList<SManga>().shuffled(), false)
                private fun unrelated() = listOf(1).shuffled()
            }
            """,
        ).count(1)
    }

    @Test
    fun defaultHeadersArgument() {
        check(
            FlowDetector.DEFAULT_HEADERS_ARGUMENT,
            sourceHeader + """

            abstract class A : KeiSource() {
                suspend fun f() = client.get("/a", headers)
                suspend fun g() = client.get("/a")
            }
            """,
        ).count(1)
    }

    @Test
    fun emptyPagesThrow() {
        check(
            FlowDetector.EMPTY_PAGES_THROW,
            sourceHeader + """

            abstract class A : KeiSource() {
                override suspend fun getPageList(chapter: SChapter): List<Page> {
                    val pages = listOf<Page>()
                    if (pages.isEmpty()) throw Exception("No pages")
                    return pages
                }
            }
            abstract class KeiSourcePageList { abstract suspend fun getPageList(chapter: SChapter): List<Page> }
            """,
        ).count(1)
    }

    @Test
    fun eagerMangaUpdateRequest() {
        check(
            FlowDetector.EAGER_UPDATE_REQUEST,
            sourceHeader + """
            import kotlinx.coroutines.async
            import kotlinx.coroutines.coroutineScope

            abstract class Base : KeiSource() {
                protected suspend fun getDetails(slug: String): SManga = parseDetails(client.get("/m/${'$'}slug"))
                protected suspend fun fetchChapterList(slug: String): List<SChapter> = parseChapters(client.get("/c/${'$'}slug"))
                protected fun parseDetails(page: Any): SManga = TODO()
                protected fun parseChapters(page: Any): List<SChapter> = TODO()
            }
            abstract class Local : Base() {
                override suspend fun getMangaUpdate(manga: SManga, chapters: List<SChapter>, fetchDetails: Boolean, fetchChapters: Boolean): SMangaUpdate {
                    val chapterList = if (fetchChapters) fetchChapterList(manga.url) else chapters
                    return SMangaUpdate(manga, chapterList)
                }
            }
            abstract class Inline : Base() {
                override suspend fun getMangaUpdate(manga: SManga, chapters: List<SChapter>, fetchDetails: Boolean, fetchChapters: Boolean) =
                    SMangaUpdate(manga, if (fetchChapters) parseChapters(client.get("/c")) else chapters)
            }
            abstract class Async : Base() {
                override suspend fun getMangaUpdate(manga: SManga, chapters: List<SChapter>, fetchDetails: Boolean, fetchChapters: Boolean) = coroutineScope {
                    val details = if (fetchDetails) async { getDetails(manga.url) } else null
                    val chapterList = if (!fetchChapters) null else async { fetchChapterList(manga.url) }
                    SMangaUpdate(manga = { details?.await() ?: manga }, chapters = { chapterList?.await() ?: chapters })
                }
            }
            abstract class Lambdas : Base() {
                override suspend fun getMangaUpdate(manga: SManga, chapters: List<SChapter>, fetchDetails: Boolean, fetchChapters: Boolean) = SMangaUpdate(
                    manga = { if (fetchDetails) getDetails(manga.url) else manga },
                    chapters = chapters@{ if (fetchChapters) fetchChapterList(manga.url) else chapters },
                )
            }
            abstract class Trailing : Base() {
                override suspend fun getMangaUpdate(manga: SManga, chapters: List<SChapter>, fetchDetails: Boolean, fetchChapters: Boolean): SMangaUpdate {
                    val page = client.get("/m")
                    return SMangaUpdate(parseDetails(page)) { if (fetchChapters) fetchChapterList(manga.url) else chapters }
                }
            }
            abstract class SameResponse : Base() {
                override suspend fun getMangaUpdate(manga: SManga, chapters: List<SChapter>, fetchDetails: Boolean, fetchChapters: Boolean): SMangaUpdate {
                    val page = client.get("/m")
                    return SMangaUpdate(parseDetails(page), if (fetchChapters) parseChapters(page) else chapters)
                }
            }
            abstract class Statement : Base() {
                override suspend fun getMangaUpdate(manga: SManga, chapters: List<SChapter>, fetchDetails: Boolean, fetchChapters: Boolean): SMangaUpdate {
                    if (fetchChapters) {
                        val page = client.get("/m")
                        return SMangaUpdate(parseDetails(page), parseChapters(page))
                    }
                    return SMangaUpdate(getDetails(manga.url), chapters)
                }
            }
            """,
        ).count(4)
    }

    // endregion

    // region Content

    @Test
    fun absoluteAndFragmentUrls() {
        check(
            ContentDetector.ABSOLUTE_URL,
            """
            package test.pkg
            import keiyoushi.source.model.*
            import org.jsoup.nodes.Element
            fun f(baseUrl: String, slug: String, e: Element) {
                SManga.create().apply { url = "${'$'}baseUrl/manga/${'$'}slug" }
                SManga.create().apply { url = e.absUrl("href") }
                SManga.create().apply { url = "/manga/${'$'}slug" }
                SManga(url = e.absUrl("href"), title = slug)
                SManga("${'$'}baseUrl/manga/${'$'}slug", slug)
                SManga("/manga/${'$'}slug", title = slug)
            }
            """,
        ).count(4)
        check(
            ContentDetector.URL_FRAGMENT,
            """
            package test.pkg
            import keiyoushi.source.model.*
            fun f(slug: String, id: Int) {
                SChapter.create().apply { url = "/read/${'$'}slug#${'$'}id" }
                SChapter.create().apply { url = "#/viewer/${'$'}id" }
                SChapter(url = "/read/${'$'}slug#${'$'}id", name = slug)
                SChapter("#/viewer/${'$'}id", slug)
            }
            """,
        ).count(2)
    }

    @Test
    fun hardcodedHost() {
        check(
            ContentDetector.HARDCODED_HOST,
            """
            package test.pkg
            import okhttp3.HttpUrl
            val HttpUrl.host: String get() = ""
            fun f(url: HttpUrl, base: String) = url.host == "www.example.com" || url.host == base || url.host == "cdn.example.org"
            """,
            source("build.gradle.kts", "keiyoushi { source { baseUrl = \"https://example.com\" } }"),
        ).count(1)
    }

    @Test
    fun urlStringSplit() {
        check(
            ContentDetector.URL_STRING_SPLIT,
            """
            package test.pkg
            import keiyoushi.source.model.SManga
            fun f(url: String, name: String) = url.substringAfterLast("/") + name.substringAfterLast("/")
            fun g(manga: SManga) = manga.url.substringAfterLast("/")
            """,
        ).count(1)
    }

    @Test
    fun collapsedTextAndDescription() {
        check(
            ContentDetector.COLLAPSED_TEXT,
            """
            package test.pkg
            fun f(html: String) = org.jsoup.Jsoup.parseBodyFragment(html).text()
            """,
        ).count(1)
        check(
            ContentDetector.MANUAL_DESCRIPTION,
            """
            package test.pkg
            fun f(n: Int) = "**Tracked:** ${'$'}n"
            """,
        ).count(1)
    }

    @Test
    fun stripMangaTitle() {
        check(
            ContentDetector.STRIP_MANGA_TITLE,
            """
            package test.pkg
            import keiyoushi.source.model.*
            fun f(text: String, mangaTitle: String) = SChapter.create().apply { name = text.removePrefix(mangaTitle).trim() }
            fun g(text: String, mangaTitle: String) = SChapter("/c", text.removePrefix(mangaTitle).trim())
            """,
        ).count(2)
    }

    @Test
    fun turnstileAndZip() {
        check(
            ContentDetector.CUSTOM_TURNSTILE,
            """
            package test.pkg
            class LunarTurnstileSolver
            class TurnstileToken(val token: String)
            """,
        ).count(1)
        check(
            ContentDetector.ZIP_INPUT_STREAM,
            """
            package test.pkg
            fun f(input: java.io.InputStream) = java.util.zip.ZipInputStream(input)
            """,
        ).count(1)
    }

    // endregion
}
