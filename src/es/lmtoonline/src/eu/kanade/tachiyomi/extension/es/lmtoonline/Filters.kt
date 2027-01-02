package eu.kanade.tachiyomi.extension.es.lmtoonline

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(
    name: String,
    val parameter: String,
    private val options: List<Pair<String, String?>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selected get() = options[state].second
}

class StatusFilter :
    SelectFilter(
        "Estado",
        "status",
        listOf(
            "Todos" to null,
            "En emisión" to "ongoing",
            "Finalizado" to "completed",
            "Pausado" to "paused",
        ),
    )

class DemographicFilter :
    SelectFilter(
        "Demografía",
        "demographic",
        listOf(
            "Todos" to null,
            "Shounen" to "shounen",
            "Shoujo" to "shoujo",
            "Seinen" to "seinen",
            "Josei" to "josei",
        ),
    )

class TypeFilter :
    SelectFilter(
        "Tipo",
        "type",
        listOf(
            "Todos" to null,
            "Manga" to "manga",
            "Manhua" to "manhua",
            "One-shot" to "oneshot",
        ),
    )

class AdultFilter :
    SelectFilter(
        "+18",
        "adult",
        listOf(
            "Todos" to null,
            "Sin +18" to "safe",
            "Solo +18" to "adult",
        ),
    )

class SortFilter :
    SelectFilter(
        "Ordenar por",
        "sort",
        listOf(
            "Título" to "title",
            "Recientes" to "recent",
            "Valoración" to "rating",
        ),
    )

class ReverseFilter : Filter.CheckBox("Invertir orden")

class ScanFilter(private val scans: List<ScanDto>) : Filter.Select<String>("Scan", arrayOf("Todos") + scans.map { it.name }) {
    val selected get() = scans.getOrNull(state - 1)?.slug
}

class GenreCheckBox(name: String) : Filter.CheckBox(name)

class GenreFilter : Filter.Group<GenreCheckBox>("Géneros", GENRES.map(::GenreCheckBox))

private val GENRES = listOf(
    "Acción",
    "Artes Marciales",
    "Aventuras",
    "Ciencia Ficción",
    "Comedia",
    "Demencia",
    "Demonios",
    "Deportes",
    "Drama",
    "Ecchi",
    "Escolares",
    "Gore",
    "Harem",
    "Isekai",
    "Juegos",
    "Magia",
    "Mecha",
    "Militar",
    "Misterio",
    "Música",
    "Parodia",
    "Policía",
    "Psicológico",
    "Recuentos de la vida",
    "Romance",
    "Romcom",
    "Samurai",
    "Sobrenatural",
    "Superpoderes",
    "Suspenso",
    "Terror",
    "Vampiros",
    "Yaoi",
    "Yuri",
)
