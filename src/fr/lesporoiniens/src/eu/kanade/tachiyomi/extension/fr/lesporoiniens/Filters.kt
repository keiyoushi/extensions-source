package eu.kanade.tachiyomi.extension.fr.lesporoiniens

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import okhttp3.HttpUrl

interface UrlFilter {
    fun addToUrl(url: HttpUrl.Builder)
}

private class SelectFilter(
    name: String,
    private val parameter: String,
    private val options: List<Pair<String, String>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        url.addQueryParameter(parameter, options[state].second)
    }
}

private class Tag(name: String) : Filter.CheckBox(name)

private class TagFilter(tags: List<TagDto>) :
    Filter.Group<Tag>("Tags", tags.map { Tag(it.name) }),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        url.addQueryParameter("tags", state.filter { it.state }.joinToString(",") { it.name })
    }
}

fun getFilters(tags: List<TagDto>?) = FilterList(
    listOfNotNull(
        SelectFilter("Trier par", "sort", SORTS),
        SelectFilter("Catégorie", "category", CATEGORIES),
        SelectFilter("Statut", "status", STATUSES),
        tags?.let { TagFilter(it) },
    ),
)

private val SORTS = listOf(
    "Dernières sorties" to "latest",
    "Titre" to "title",
    "Mieux notées" to "rating",
    "Populaires" to "popular",
    "Cette semaine" to "weekly",
)

private val CATEGORIES = listOf(
    "Toutes" to "",
    "Shonen" to "shonen",
    "Seinen" to "seinen",
    "Shojo" to "shojo",
    "Josei" to "josei",
)

private val STATUSES = listOf(
    "Tous" to "",
    "En cours" to "en_cours",
    "Terminé" to "termine",
    "Abandonné" to "abandonne",
    "En pause" to "en_pause",
    "À venir" to "a_venir",
)
