@file:Suppress("unused")

package eu.kanade.tachiyomi.source

interface Source {
    val id: Long
    val name: String
}

interface SourceFactory {
    fun createSources(): List<Source>
}
