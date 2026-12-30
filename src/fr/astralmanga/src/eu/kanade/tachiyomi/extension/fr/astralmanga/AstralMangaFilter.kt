package eu.kanade.tachiyomi.extension.fr.astralmanga

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import okhttp3.HttpUrl

interface UrlFilter {
    fun addToUrl(url: HttpUrl.Builder)
}

private val SORTS = listOf(
    "Titre" to "title",
    "Popularité" to "note",
    "Année de publication" to "publishDate",
)

class SortFilter :
    Filter.Sort("Trier par", SORTS.map { it.first }.toTypedArray(), Selection(0, true)),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        val selection = state!!
        url.addQueryParameter("sortBy", SORTS[selection.index].second)
        url.addQueryParameter("sortOrder", if (selection.ascending) "asc" else "desc")
    }
}

class Option(name: String, val value: String) : Filter.TriState(name)

class OptionsFilter(name: String, private val parameter: String, options: List<Option>) :
    Filter.Group<Option>(name, options),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        url.addOptions("included$parameter", state.filter { it.isIncluded() })
        url.addOptions("excluded$parameter", state.filter { it.isExcluded() })
    }

    private fun HttpUrl.Builder.addOptions(name: String, options: List<Option>) {
        if (options.isNotEmpty()) addQueryParameter(name, options.joinToString(",") { it.value })
    }
}

private fun statusFilter() = OptionsFilter(
    "Statut",
    "Statuses",
    listOf(
        Option("En cours", "ON_GOING"),
        Option("Terminé", "COMPLETED"),
        Option("En pause", "PAUSED"),
        Option("Annulé", "ABORTED"),
    ),
)

private fun typeFilter() = OptionsFilter(
    "Type",
    "Types",
    listOf(
        Option("Manga", "MANGA"),
        Option("Manhwa", "MANHWA"),
        Option("Manhua", "MANHUA"),
        Option("Novel", "NOVEL"),
    ),
)

fun getFilters(genres: List<String>?) = FilterList(
    listOfNotNull(
        SortFilter(),
        statusFilter(),
        typeFilter(),
        genres?.let { names -> OptionsFilter("Genres", "Genres", names.map { Option(it, it) }) },
    ),
)
