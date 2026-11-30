@file:Suppress("unused")

package eu.kanade.tachiyomi.source

import eu.kanade.tachiyomi.annotations.PreviewApi
import eu.kanade.tachiyomi.source.model.SManga

interface Source {
    val id: Long
    val name: String
}

interface SourceFactory {
    fun createSources(): List<Source>
}

/** A source the app can hand a URL to. */
@PreviewApi("t")
interface ResolvableSource : Source {
    fun canResolve(url: String): Boolean
    fun resolve(url: String): Resource?
    suspend fun fetch(url: String): Resource

    sealed interface Resource {
        data class Manga(val manga: SManga, val rating: SManga.Rating?) : Resource
        data object Nothing : Resource

        /** A sealed case of its own: every concrete case converts. */
        sealed interface Listing : Resource {
            data class Page(val number: Int) : Listing
        }
    }
}

/** A callback the extension hands the app, and the app hands back. */
@PreviewApi("t")
interface MetaListener {
    fun onMeta(rating: SManga.Rating?, all: List<SManga.Rating>): String
}
