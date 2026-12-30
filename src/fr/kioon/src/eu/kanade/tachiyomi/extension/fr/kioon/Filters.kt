package eu.kanade.tachiyomi.extension.fr.kioon

import eu.kanade.tachiyomi.source.model.Filter

enum class SortOrder(val label: String) {
    TITLE("A à Z"),
    NEWEST("Du plus récent"),
    OLDEST("Du plus ancien"),
}

class SortFilter : Filter.Select<String>("Trier par", SortOrder.entries.map { it.label }.toTypedArray()) {
    val selected get() = SortOrder.entries[state]
}

class YearFilter(private val years: List<Int>) : Filter.Select<String>("Année", arrayOf("Toutes") + years.map { it.toString() }) {
    val selected get() = years.getOrNull(state - 1)
}
