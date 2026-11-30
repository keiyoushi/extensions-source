@file:Suppress("unused")

package eu.kanade.tachiyomi

import eu.kanade.tachiyomi.annotations.PreviewApi

object AppInfo {
    fun getVersionCode(): Int = 7

    @PreviewApi("t")
    fun getTags(): Set<String> = setOf("rating")

    @PreviewApi("t")
    fun getLabel(): String? = "preview-app"

    @PreviewApi("t")
    fun getMetaVersion(): Int = 3
}

/** An app service missing entirely on old apps, like ImageDecoder. */
@PreviewApi("t")
object Decoder {
    @PreviewApi("t")
    fun decode(input: String): String = "decoded $input"
}
