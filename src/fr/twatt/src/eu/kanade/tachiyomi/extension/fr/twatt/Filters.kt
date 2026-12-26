package eu.kanade.tachiyomi.extension.fr.twatt

import eu.kanade.tachiyomi.source.model.Filter

open class ValueFilter(name: String, private val options: List<Pair<String, String?>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val value get() = options[state].second
}

class TypeFilter :
    ValueFilter(
        "Type",
        listOf(
            "Tous les types" to null,
            "Manhwa" to "manhwa",
            "Manhua" to "manhua",
        ),
    )

class StatusFilter :
    ValueFilter(
        "Statut",
        listOf(
            "Tous les statuts" to null,
            "En cours" to "ongoing",
            "Terminé" to "completed",
            "En pause" to "paused",
        ),
    )
