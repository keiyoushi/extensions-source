package eu.kanade.tachiyomi.extension.es.jeazscans

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(name: String, private val options: List<Pair<String, String?>>, default: String? = null) : Filter.Select<String>(name, options.map { it.first }.toTypedArray(), options.indexOfFirst { it.second == default }) {
    val value get() = options[state].second
}

class SortFilter(default: String) :
    SelectFilter(
        "Ordenar por",
        listOf(
            "Actualizados recientemente" to "actualizado",
            "Más populares" to "vistas",
            "Mejor valorados" to "votos",
            "Nuevas incorporaciones" to "nuevo",
            "Más antiguos" to "viejo",
            "Título A–Z" to "az",
            "Título Z–A" to "za",
        ),
        default,
    ) {
    companion object {
        const val POPULAR = "vistas"
        const val LATEST = "actualizado"
    }
}

class TypeFilter :
    SelectFilter(
        "Tipo",
        listOf("Todos" to null, "Manhua" to "manhua", "Manhwa" to "manhwa", "Manga" to "manga"),
    )

class StatusFilter :
    SelectFilter(
        "Estado",
        listOf(
            "Todos" to null,
            "En emisión" to "emision",
            "Finalizado" to "finalizado",
            "Pausado" to "pausado",
            "Hiatus" to "hiatus",
        ),
    )

class Genre(name: String) : Filter.CheckBox(name)

class GenreFilter(genres: List<String>) : Filter.Group<Genre>("Géneros", genres.map(::Genre))
