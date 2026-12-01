package keiyoushi.lint.detectors

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.SourceCodeScanner
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiEnumConstant
import com.intellij.psi.PsiField
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiModifierListOwner
import com.intellij.psi.PsiType
import keiyoushi.lint.issue
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UCallableReferenceExpression
import org.jetbrains.uast.UClass
import org.jetbrains.uast.UClassLiteralExpression
import org.jetbrains.uast.UElement
import org.jetbrains.uast.UMethod
import org.jetbrains.uast.UQualifiedReferenceExpression
import org.jetbrains.uast.USimpleNameReferenceExpression
import org.jetbrains.uast.UTypeReferenceExpression
import org.jetbrains.uast.UVariable
import org.jetbrains.uast.getParentOfType

/**
 * Uses of the stub's `@PreviewApi` members and types (CONTRIBUTING.md, "Preview API"): an app without them fails such
 * a use, so sources use core's models (`keiyoushi.source.model`) and core's copies of the interfaces and objects,
 * which only touch the app's members it has. Inside an override of a member the app calls on the source
 * (`getMigrations`, `getFullChapter`), the preview types it names are fine: an app without them never calls it.
 */
class PreviewApiDetector :
    Detector(),
    SourceCodeScanner {

    override fun getApplicableUastTypes(): List<Class<out UElement>> = listOf(
        UCallExpression::class.java,
        USimpleNameReferenceExpression::class.java,
        UCallableReferenceExpression::class.java,
        UClassLiteralExpression::class.java,
        UTypeReferenceExpression::class.java,
        UVariable::class.java,
        UMethod::class.java,
        UClass::class.java,
    )

    override fun createUastHandler(context: JavaContext): UElementHandler? = if (context.uastFile?.packageName.isStub()) {
        null
    } else {
        object : UElementHandler() {
            private val reported = mutableSetOf<Int>()

            override fun visitCallExpression(node: UCallExpression) {
                report(node, node.resolve() ?: node.classReference?.resolve())
            }

            override fun visitSimpleNameReferenceExpression(node: USimpleNameReferenceExpression) {
                val target = node.resolve()
                // A class as the receiver of a qualified reference: its member is checked
                if (target is PsiClass && isReceiver(node)) return
                // A constant is inlined at compile time
                if (target is PsiField && target !is PsiEnumConstant && target.computeConstantValue() != null) return
                report(node, target)
            }

            override fun visitCallableReferenceExpression(node: UCallableReferenceExpression) = report(node, node.resolve())

            override fun visitClassLiteralExpression(node: UClassLiteralExpression) = reportType(node, node.type)

            override fun visitTypeReferenceExpression(node: UTypeReferenceExpression) {
                if (node.uastParent !is UVariable) reportType(node, node.type)
            }

            override fun visitVariable(node: UVariable) {
                // An inferred type comes from the initializer, checked on its own
                node.typeReference?.let { reportType(it, node.type) }
            }

            override fun visitMethod(node: UMethod) {
                if (node.returnTypeReference == null && !node.isConstructor) reportType(node, node.returnType)
            }

            override fun visitClass(node: UClass) {
                // Directly or through another supertype: the class fails to load on an app without the type
                previewSupertype(node.javaPsi, mutableSetOf())?.let {
                    if (!allowed(node)) context.report(PREVIEW_API, node, context.getNameLocation(node), "`${it.name}` is preview API: implement core's copy instead")
                }
            }

            private fun reportType(node: UElement, type: PsiType?) {
                val cls = (type as? PsiClassType)?.let { t -> listOfNotNull(t.resolve()) + t.parameters.mapNotNull { (it as? PsiClassType)?.resolve() } }.orEmpty()
                report(node, cls.firstOrNull(::isPreview))
            }

            private fun report(node: UElement, target: PsiElement?) {
                if (target == null || !isPreview(target) || allowed(node)) return
                // A property's accessor by the property's name
                val name = (target as? PsiMember)?.name?.replace(ACCESSOR) { it.groupValues[1].lowercase() } ?: return
                // One report per line: a reference reaches here as an expression, its type and its qualifier
                if (!reported.add(context.getLocation(node).start?.line ?: -1)) return
                context.report(PREVIEW_API, node, context.getLocation(node), "`$name` is preview API, missing on older apps: use core's models (`keiyoushi.source.model`) or core's copy")
            }
        }
    }

    // Part of the receiver of a qualified reference (`A.B` in `A.B.c`)
    private fun isReceiver(node: UElement): Boolean {
        var current = node
        var parent = current.uastParent
        while (parent is UQualifiedReferenceExpression) {
            if (parent.receiver == current) return true
            current = parent
            parent = current.uastParent
        }
        return false
    }

    // The stub declares the preview API
    private fun String?.isStub() = this != null && STUB_PACKAGES.any { this == it || startsWith("$it.") }

    // Inside an override of a member the app calls on the source: an app without it never runs this
    private fun allowed(node: UElement): Boolean {
        var method = node.getParentOfType<UMethod>(true)
        while (method != null) {
            if (method.javaPsi.findSuperMethods().any(::isPreview)) return true
            method = method.getParentOfType<UMethod>(true)
        }
        return false
    }

    private fun previewSupertype(cls: PsiClass, seen: MutableSet<PsiClass>): PsiClass? {
        for (s in cls.supers) {
            if (!seen.add(s)) continue
            if (isPreview(s)) return s
            previewSupertype(s, seen)?.let { return it }
        }
        return null
    }

    // The element, or a class it is declared in, carries @PreviewApi
    private fun isPreview(element: PsiElement?): Boolean {
        var current = element
        while (current != null && current !is PsiFile) {
            if ((current as? PsiModifierListOwner)?.annotations?.any { it.qualifiedName == PREVIEW_API_ANNOTATION } == true) return true
            if (current is PsiMethod && current.isConstructor && isPreview(current.containingClass)) return true
            current = (current as? PsiMember)?.containingClass
        }
        return false
    }

    companion object {
        /** The stub's annotation; also in compiler/.../ModelProcessor.kt (PREVIEW_API). */
        private const val PREVIEW_API_ANNOTATION = "eu.kanade.tachiyomi.annotations.PreviewApi"
        private val STUB_PACKAGES = listOf("eu.kanade.tachiyomi.source", "eu.kanade.tachiyomi.util", "eu.kanade.tachiyomi.annotations", "tachiyomix")
        private val ACCESSOR = Regex("^(?:get|set|is)([A-Z])")

        val PREVIEW_API = issue<PreviewApiDetector>(
            "KeiPreviewApi",
            "Preview API used directly",
            "Members and types marked `@PreviewApi` in the stub are missing on apps that don't have them yet, so a direct use fails there. Use core's models (`keiyoushi.source.model.SManga`, ...), which carry every member and set the app's only where it has them, and core's copies of the interfaces and objects (`keiyoushi.source.ResolvableSource`, `keiyoushi.utils.ImageDecoder`). Overriding a member the app calls on the source (`getMigrations`, `getFullChapter`) is fine, with the types it names.",
            severity = Severity.ERROR,
        )

        val ISSUES = listOf(PREVIEW_API)
    }
}
