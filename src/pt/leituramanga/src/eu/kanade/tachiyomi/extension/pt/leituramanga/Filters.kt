package eu.kanade.tachiyomi.extension.pt.leituramanga

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter<T>(name: String, private val options: List<Pair<String, T>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selectedValue: T
        get() = options[state].second
}

class GenreFilter(genres: List<GenreDto>) : SelectFilter<String?>("Gêneros", listOf("Todos" to null) + genres.map { it.name to it.id })

class StatusFilter :
    SelectFilter<String?>(
        "Status",
        listOf(
            "Todos" to null,
            "Em breve" to "0",
            "Em andamento" to "1",
            "Completo" to "2",
            "Cancelado" to "3",
            "Em pausa" to "4",
        ),
    )

class SortFilter :
    SelectFilter<String>(
        "Ordenar por",
        listOf(
            "Atualização" to "time",
            "Visualizações" to "view",
            "Avaliação" to "rate",
        ),
    )
