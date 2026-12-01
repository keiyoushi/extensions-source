@file:Suppress("unused")

package eu.kanade.tachiyomi.source

import eu.kanade.tachiyomi.annotations.PreviewApi
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import tachiyomix.source.Migration

interface Source {
    val id: Long

    @get:PreviewApi("t", absent = "")
    val language: String

    @PreviewApi("t")
    fun getMigrations(): List<Migration> = emptyList()
}

@PreviewApi("t")
interface ResolvableSource {
    fun canResolve(url: String): Boolean

    suspend fun getResource(url: String): Resource

    @PreviewApi("t")
    sealed interface Resource {
        @PreviewApi("t")
        data class Manga(val manga: SManga, val chapter: SChapter? = null) : Resource
    }
}
