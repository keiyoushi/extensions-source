package eu.kanade.tachiyomi.extension.es.lectormonline

import eu.kanade.tachiyomi.source.model.Filter

class SortFilter(index: Int = POPULAR) :
    Filter.Sort(
        "Ordenar por",
        SORTS.map { it.first }.toTypedArray(),
        Selection(index, false),
    ) {
    val sort get() = SORTS[state?.index ?: POPULAR].second
    val isDesc get() = state?.ascending != true

    companion object {
        const val LATEST = 0
        const val POPULAR = 1

        private val SORTS = listOf(
            "Capítulos recientes" to "recent_chapter",
            "Más populares" to "views",
            "Más nuevos" to "created_at",
        )
    }
}

class GenreCheckBox(name: String) : Filter.CheckBox(name)

class GenreFilter(genres: List<String>) : Filter.Group<GenreCheckBox>("Géneros", genres.map(::GenreCheckBox))
