// A fake app that has every preview member: the lib stub the pass reads, and the "preview app" in the tests.
@file:Suppress("unused")

package eu.kanade.tachiyomi.annotations

@Retention(AnnotationRetention.BINARY)
annotation class PreviewApi(val since: String, val absent: String = "")
