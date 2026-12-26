package eu.kanade.tachiyomi.extension.fr.toonaki

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import okhttp3.HttpUrl

interface UrlFilter {
    fun addToUrl(url: HttpUrl.Builder)
}

private class SelectFilter(
    name: String,
    private val parameter: String,
    private val options: List<Pair<String, String?>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        options[state].second?.let { url.addQueryParameter(parameter, it) }
    }
}

private class Genre(name: String) : Filter.TriState(name)

private class GenreFilter(genres: List<String>) :
    Filter.Group<Genre>("Genres", genres.map(::Genre)),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        state.filter { it.isIncluded() }.forEach { url.addQueryParameter("include", it.name) }
        state.filter { it.isExcluded() }.forEach { url.addQueryParameter("exclude", it.name) }
    }
}

fun getFilters(genres: List<String>?) = FilterList(
    listOfNotNull(
        SelectFilter("Trier par", "sort", SORTS),
        SelectFilter("Statut", "status", STATUSES),
        genres?.let(::GenreFilter),
    ),
)

private val SORTS = listOf(
    "Populaire" to null,
    "Plus suivis" to "follows",
    "Plus aimés" to "likes",
    "Mieux notés" to "rating",
    "Plus vues" to "views",
    "Nouveautés" to "updates",
    "De A à Z" to "a-z",
)

private val STATUSES = listOf(
    "Tous les statuts" to null,
    "En cours" to "ONGOING",
    "Terminé" to "COMPLETED",
    "En pause" to "HIATUS",
)
