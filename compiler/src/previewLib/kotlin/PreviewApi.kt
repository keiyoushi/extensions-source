// A fake stub shaped like the real one (stub/), which is also an app that has every preview member.
@file:Suppress("unused")

package eu.kanade.tachiyomi.annotations

@Retention(AnnotationRetention.BINARY)
@Target(
    AnnotationTarget.CLASS,
    AnnotationTarget.CONSTRUCTOR,
    AnnotationTarget.FIELD,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY_GETTER,
    AnnotationTarget.PROPERTY_SETTER,
)
annotation class PreviewApi(val since: String, val absent: String = "")
