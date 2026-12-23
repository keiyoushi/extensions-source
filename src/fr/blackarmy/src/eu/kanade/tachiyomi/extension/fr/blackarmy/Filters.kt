package eu.kanade.tachiyomi.extension.fr.blackarmy

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

open class SelectFilter(
    name: String,
    private val parameter: String,
    private val options: List<Pair<String, String?>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    fun addTo(url: HttpUrl.Builder) {
        options[state].second?.let { url.addQueryParameter(parameter, it) }
    }
}

class SortFilter :
    SelectFilter(
        "Trier par",
        "r_sort",
        listOf(
            "Plus populaires" to "popular",
            "Dernières sorties" to "latest",
            "Ordre A-Z" to "az",
        ),
    )

class StatusFilter :
    SelectFilter(
        "Statut",
        "r_status",
        listOf(
            "Tous" to null,
            "En cours" to "En cours",
            "Terminé" to "Terminé",
            // The site's form sends "En pause", which no series has
            "En pause" to "Hiatus",
        ),
    )

class GenreFilter(genres: List<Pair<String, String>>) : SelectFilter("Genre", "r_genre", listOf("Tous" to null) + genres)
