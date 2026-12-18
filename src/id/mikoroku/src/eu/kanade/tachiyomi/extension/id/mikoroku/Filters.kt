package eu.kanade.tachiyomi.extension.id.mikoroku

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(name: String, private val options: List<Pair<String, String?>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selected get() = options[state].second
}

class SortFilter : SelectFilter("Urutkan", listOf("Terbaru" to null, "A–Z" to "az", "Z–A" to "za"))

class TypeFilter : SelectFilter("Daftar", listOf("Semua" to null, "Manga" to "manga", "Hentai" to "hentai"))

class GenreFilter(genres: List<String>) : SelectFilter("Genre", listOf<Pair<String, String?>>("Semua" to null) + genres.map { it to it })
