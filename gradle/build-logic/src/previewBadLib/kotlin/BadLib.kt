@file:Suppress("unused")

package eu.kanade.tachiyomi.bad

import eu.kanade.tachiyomi.annotations.PreviewApi

/** Lib declarations the core generator must reject. */
@PreviewApi("t")
data class Mutable(var x: Int)

open class Filter

@PreviewApi("t")
class RangeFilter : Filter()

@PreviewApi("t")
data class Stubbed(val x: Int) {
    fun twice(): Int = throw Exception("Stub!")
}
