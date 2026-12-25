package eu.kanade.tachiyomi.extension.es.nexusscanlation

import eu.kanade.tachiyomi.source.model.Filter

class SortFilter :
    SelectFilter(
        "Ordenar por",
        "orden",
        listOf(
            "Popular" to "popular",
            "Nuevo" to "nuevo",
            "A–Z" to "az",
            "Rating" to "rating",
        ),
    )

class StatusFilter :
    SelectFilter(
        "Estado",
        "estado",
        listOf(
            "Todos" to null,
            "En Emisión" to "en_emision",
            "Completado" to "finalizado",
            "En Pausa" to "pausado",
            "Cancelado" to "cancelado",
            "Próximamente" to "proximamente",
        ),
    )

class TypeFilter :
    SelectFilter(
        "Tipo",
        "tipo",
        listOf(
            "Todos" to null,
            "Manhwa" to "manhwa",
            "Manga" to "manga",
            "Manhua" to "manhua",
            "Manfra" to "manfra",
            "Doujinshi" to "doujinshi",
        ),
    )

class RatingFilter :
    SelectFilter(
        "Clasificación",
        "clasificacion",
        listOf(
            "Todos" to null,
            "+15" to "+15",
            "+18" to "+18",
        ),
    )

class GenreFilter(genres: List<Pair<String, String>>) :
    SelectFilter(
        "Género",
        "genero",
        listOf("Todos" to null) + genres,
    )

// The author's full name, in any case
class AuthorFilter : Filter.Text("Autor (nombre completo)")

abstract class SelectFilter(
    name: String,
    val parameter: String,
    private val options: List<Pair<String, String?>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selectedValue get() = options[state].second
}
