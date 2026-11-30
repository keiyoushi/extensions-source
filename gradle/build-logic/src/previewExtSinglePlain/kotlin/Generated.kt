package keiyoushi.source

import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource

/** Single-source entry point using preview members, no preview interface: stays the source class. */
internal class Generated : HttpSource() {
    override val id = 3L
    override val name = "single-plain"

    fun exercise(): String = SManga.create().apply { altTitles = listOf("y") }.altTitles.toString()
}
