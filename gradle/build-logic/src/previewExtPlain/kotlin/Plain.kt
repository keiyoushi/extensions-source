@file:Suppress("unused")

package plain

import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource

/** Uses preview members but implements no preview interface: no factory conversion. */
class ShimSource : HttpSource() {
    override val id = 1L
    override val name = "shim"

    override fun ratings(): List<SManga.Rating> = listOf(SManga.Rating(1.0, 2))

    fun exercise(): String {
        val m = SManga.create()
        m.altTitles = listOf("x")
        // Through the app type the call still reaches this class's own override, with its own types.
        return "${m.altTitles}/${ratings().single().max}/${(this as HttpSource).ratings().single().max}"
    }
}

class UntouchedSource : HttpSource() {
    override val id = 2L
    override val name = "untouched"
}
