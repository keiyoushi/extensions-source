package eu.kanade.tachiyomi.multisrc.blossomscans

import eu.kanade.tachiyomi.source.model.Filter

open class UriPartFilter(displayName: String, private val vals: Array<Pair<String, String>>) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
    fun toUriPart() = vals[state].second
}

class SortFilter(siteName: String) :
    UriPartFilter(
        "Trier par",
        arrayOf(
            "Popularité" to "popularity",
            "Favoris" to "favorites",
            "Récents" to "recent",
            "Nouvelles séries" to "new",
            "A - Z" to "alphabetical",
            // The site's own series: the value stays "blossom" on every site of the theme
            "🌸 $siteName" to "blossom",
            "👑 VIP" to "premium",
        ),
    )

class StatusFilter :
    UriPartFilter(
        "Statut",
        arrayOf(
            "Tous" to "",
            "En cours" to "ongoing",
            "Terminé" to "completed",
        ),
    )

class GenreCheckBox(name: String) : Filter.CheckBox(name)

class GenreFilter(genres: List<String>) :
    Filter.Group<GenreCheckBox>(
        "Genres",
        genres.map(::GenreCheckBox),
    ) {
    fun toUriPart(): String = state.filter { it.state }.joinToString(",") { it.name }
}
