package eu.kanade.tachiyomi.extension.es.nartag

import eu.kanade.tachiyomi.source.model.Filter

class SortFilter(state: Int = 0) : Filter.Select<String>("Ordenar por", sortOptions.map { it.first }.toTypedArray(), state)

class SelectFilter(name: String, val param: String, private val options: List<String>) : Filter.Select<String>(name, (listOf("Todos") + options).toTypedArray()) {
    val selected get() = options.getOrNull(state - 1)
}

val sortOptions = listOf(
    "Más visto" to "views",
    "Actualizado" to "updated",
    "Mejor valorado" to "rating",
    "A-Z" to "title",
)

val typeOptions = listOf("Manga", "Manhwa", "Manhua", "Doujinshi", "Other")

val statusOptions = listOf("Ongoing", "Completed", "Hiatus", "Cancelled")
