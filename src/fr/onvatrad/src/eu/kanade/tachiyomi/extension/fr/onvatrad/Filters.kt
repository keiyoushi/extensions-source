package eu.kanade.tachiyomi.extension.fr.onvatrad

import eu.kanade.tachiyomi.source.model.Filter

class SectionFilter :
    Filter.Select<String>(
        "Section",
        arrayOf("Toutes", "Pornhwa VF", "Mangas verticaux"),
    ) {
    val category: String?
        get() = when (state) {
            1 -> "4"
            2 -> "13"
            else -> null
        }
}

class StatusFilter :
    Filter.Select<String>(
        "Statut",
        arrayOf("Tous", "En cours", "Terminés"),
    ) {
    val category: String?
        get() = when (state) {
            1 -> "10"
            2 -> "11"
            else -> null
        }
}
