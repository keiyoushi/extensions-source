@file:Suppress("unused")

package eu.kanade.tachiyomi.source.online

import eu.kanade.tachiyomi.annotations.PreviewApi
import eu.kanade.tachiyomi.source.MetaListener
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SManga

abstract class HttpSource : Source {
    var listener: MetaListener? = null

    /** Open method the app calls; its signature has a preview type. */
    @PreviewApi("t")
    open fun pageRating(page: Int): SManga.Rating? = null

    /** Open method the app calls whose JVM descriptor is the same with relocated types (like getMigrations). */
    @PreviewApi("t")
    open fun ratings(): List<SManga.Rating> = emptyList()

    /** Open property the app reads, typed with a preview type. */
    @get:PreviewApi("t")
    open val cover: SManga.Rating? get() = null

    /** Open method without preview types, called through super by the extension. */
    @PreviewApi("t")
    open fun hint(): String? = "app-hint"

    @PreviewApi("t")
    fun registerListener(listener: MetaListener) {
        this.listener = listener
    }

    @PreviewApi("t")
    fun appListener(): MetaListener? = object : MetaListener {
        override fun onMeta(rating: SManga.Rating?, all: List<SManga.Rating>) = "app saw ${rating?.value} and ${all.size}"
    }

    @PreviewApi("t")
    fun thumbnail(): eu.kanade.tachiyomi.source.model.Thumb? = eu.kanade.tachiyomi.source.model.Thumb("app-thumb", 2.0)
}
