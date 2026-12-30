package eu.kanade.tachiyomi.extension.fr.solarisscans

import eu.kanade.tachiyomi.source.model.Filter

open class UriPartFilter(
    displayName: String,
    private val vals: Array<Pair<String, String>>,
) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
    fun toUriPart() = vals[state].second
}

class SortFilter :
    UriPartFilter(
        "Tri",
        arrayOf(
            "Popularité" to "popular",
            "Ajout récent" to "newest",
            "Dernière mise à jour" to "updated",
            "Mieux notées" to "rating",
            "Tendances · 7 jours" to "trending7",
            "Tendances · 30 jours" to "trending30",
            "Titre A–Z" to "title",
        ),
    )

class CheckBoxVal(name: String) : Filter.CheckBox(name)

class StatusFilter :
    Filter.Group<CheckBoxVal>(
        "Statut",
        listOf(
            CheckBoxVal("En cours"),
            CheckBoxVal("Terminé"),
            CheckBoxVal("En pause"),
            CheckBoxVal("Abandonné"),
        ),
    ) {
    fun toUriParts(): List<String> {
        val values = listOf("on-going", "end", "on-hold", "canceled")
        return state.mapIndexedNotNull { index, checkBox ->
            values.getOrNull(index)?.takeIf { checkBox.state }
        }
    }
}

class TypeFilter :
    UriPartFilter(
        "Type d’œuvre",
        arrayOf(
            "Tous" to "",
            "Manhwa" to "KR",
            "Manhua" to "CN",
            "Manga" to "JP",
        ),
    )
