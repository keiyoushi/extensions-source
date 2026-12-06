package keiyoushi.lint

import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Context
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Location
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiParameter
import org.jetbrains.kotlin.psi.KtCallElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UClass
import org.jetbrains.uast.UElement
import org.jetbrains.uast.UExpression
import org.jetbrains.uast.ULambdaExpression
import org.jetbrains.uast.UMethod
import org.jetbrains.uast.UParenthesizedExpression
import org.jetbrains.uast.UPolyadicExpression
import org.jetbrains.uast.UQualifiedReferenceExpression
import org.jetbrains.uast.evaluateString
import org.jetbrains.uast.getParentOfType
import org.jetbrains.uast.skipParenthesizedExprDown
import org.jetbrains.uast.tryResolve
import java.io.File

val KEIYOUSHI: Category = Category.create("Keiyoushi", 75)

const val HTTP_SOURCE = "eu.kanade.tachiyomi.source.online.HttpSource"
const val KEI_SOURCE = "keiyoushi.source.KeiSource"
val SMANGA_FQNS = setOf("eu.kanade.tachiyomi.source.model.SManga", "keiyoushi.source.model.SManga")
val SCHAPTER_FQNS = setOf("eu.kanade.tachiyomi.source.model.SChapter", "keiyoushi.source.model.SChapter")
const val OKHTTP_INTERCEPTOR = "okhttp3.Interceptor"

/**
 * The arguments of an `SManga(...)`/`SChapter(...)` constructor call, by the field each one sets.
 *
 * Read from the Kotlin PSI: UAST lowers an argument like `t ?: ""` into temporary declarations without source.
 */
fun modelConstructorArguments(call: UCallExpression, constructor: PsiMethod): Map<String, KtExpression> {
    val owner = constructor.containingClass?.qualifiedName
    if (owner !in SMANGA_FQNS && owner !in SCHAPTER_FQNS) return emptyMap()
    val arguments = (call.sourcePsi as? KtCallElement)?.valueArguments ?: return emptyMap()
    val parameters = constructor.parameterList.parameters
    return arguments.withIndex().mapNotNull { (index, argument) ->
        val field = argument.getArgumentName()?.asName?.identifier ?: parameters.getOrNull(index)?.name ?: return@mapNotNull null
        argument.getArgumentExpression()?.let { field to it }
    }.toMap()
}

/**
 * The `SManga`/`SChapter` field [this] refers to (`url`, `manga.url`, the lib's `setUrl`), as its class's qualified
 * name and the field name, or null when it isn't one.
 *
 * A property declared in a constructor resolves to that constructor's parameter when its class is source in the same
 * module (as in the lint tests), and to its accessors when it is compiled.
 */
fun UExpression.modelField(): Pair<String, String>? {
    val (owner, name) = when (val resolved = tryResolve()) {
        is PsiMember -> resolved.containingClass?.qualifiedName to resolved.name
        is PsiParameter -> (resolved.declarationScope as? PsiMethod)?.takeIf { it.isConstructor }?.containingClass?.qualifiedName to resolved.name
        else -> return null
    }
    if (owner == null || name == null || (owner !in SMANGA_FQNS && owner !in SCHAPTER_FQNS)) return null
    return owner to name.replace(ACCESSOR_PREFIX, "").replaceFirstChar { it.lowercase() }
}

private val ACCESSOR_PREFIX = Regex("""^(get|set)(?=[A-Z])""")

inline fun <reified T : Detector> issue(
    id: String,
    brief: String,
    explanation: String,
    severity: Severity = Severity.WARNING,
    priority: Int = 5,
): Issue = Issue.create(
    id = id,
    briefDescription = brief,
    explanation = explanation.trimIndent(),
    category = KEIYOUSHI,
    priority = priority,
    severity = severity,
    implementation = Implementation(T::class.java, Scope.JAVA_FILE_SCOPE),
)

/** The call at the end of a receiver chain: `a.b().c()` → `c()`. */
fun UExpression?.asCall(): UCallExpression? = when (val e = this?.skipParenthesizedExprDown()) {
    is UCallExpression -> e
    is UQualifiedReferenceExpression -> e.selector as? UCallExpression
    else -> null
}

fun UExpression?.stringValue(): String? = this?.skipParenthesizedExprDown()?.evaluateString()

fun PsiMethod.inClass(vararg names: String): Boolean = containingClass?.qualifiedName in names

fun JavaContext.inInterceptor(element: UElement): Boolean {
    var cls = element.getParentOfType<UClass>(true)
    while (cls != null) {
        if (evaluator.implementsInterface(cls.javaPsi, OKHTTP_INTERCEPTOR, false)) return true
        cls = cls.getParentOfType<UClass>(true)
    }
    if (element.getParentOfType<UMethod>(true)?.name == "intercept") return true
    // `addInterceptor { chain -> ... }`
    var lambda = element.getParentOfType<ULambdaExpression>(true)
    while (lambda != null) {
        val call = lambda.uastParent as? UCallExpression
        if (call?.methodName in INTERCEPTOR_ADDERS) return true
        lambda = lambda.getParentOfType<ULambdaExpression>(true)
    }
    return false
}

// `addInterceptor { }` and the `Interceptor { chain -> }` SAM constructor
private val INTERCEPTOR_ADDERS = setOf("addInterceptor", "addNetworkInterceptor", "Interceptor")

fun UElement.enclosingMethodName(): String? = getParentOfType<UMethod>(true)?.name

/** The parent call of an argument, looking through Kotlin's string template wrapper. */
fun UElement.argumentOf(): UCallExpression? {
    var parent = uastParent
    while (parent is UPolyadicExpression || parent is UParenthesizedExpression) parent = parent.uastParent
    return parent as? UCallExpression
}

/** The argument passed for [parameter], whatever order named arguments were written in. */
fun JavaContext.argument(node: UCallExpression, method: PsiMethod, parameter: String): UExpression? = evaluator.computeArgumentMapping(node, method).entries.firstOrNull { it.value.name == parameter }?.key

/** For a call, just the call (name and arguments) rather than the whole receiver chain. */
fun JavaContext.loc(node: UElement): Location = if (node is UCallExpression) getCallLocation(node, includeReceiver = false, includeArguments = true) else getLocation(node)

/** What the module's `build.gradle.kts` (the nearest one above the file, holding the `source {}` blocks) says about `baseUrl`. */
class BuildScript(context: Context) {
    private val file = generateSequence(context.file.parentFile) { it.parentFile }.map { File(it, "build.gradle.kts") }.firstOrNull { it.isFile }
    private val text = file?.readText().orEmpty()

    val isTheme = file?.parentFile?.parentFile?.name == "lib-multisrc"

    /** `baseUrl` can change while the source runs: a mirror or custom-URL preference. */
    val hasDynamicBaseUrl = "mirrors(" in text || "custom(" in text

    /** Hosts of every URL in the script (the `baseUrl`s and mirrors). */
    val baseUrlHosts by lazy { URL_HOST.findAll(text).map { it.groupValues[1].lowercase().removePrefix("www.") }.toSet() }
}

private val URL_HOST = Regex("""https?://([^/"\s:]+)""")
