package eu.kanade.tachiyomi.extension.id.sektedoujin

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(name: String, private val options: List<String>) : Filter.Select<String>(name, (listOf("Semua") + options).toTypedArray()) {
    val value get() = if (state == 0) null else options[state - 1]
}

class GenreFilter(genres: List<String>) : SelectFilter("Genre", genres)

class TypeFilter : SelectFilter("Tipe", listOf("Manhwa", "Manga", "Manhua", "Doujinshi"))

class StatusFilter : SelectFilter("Status", listOf("Ongoing", "Completed", "Hiatus"))
