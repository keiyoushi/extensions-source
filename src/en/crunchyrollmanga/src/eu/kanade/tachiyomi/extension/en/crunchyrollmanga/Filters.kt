package eu.kanade.tachiyomi.extension.en.crunchyrollmanga

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(displayName: String, private val vals: Array<Pair<String, String>>) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
    val value: String
        get() = vals[state].second
}

class CheckBoxFilter(name: String, val value: String) : Filter.CheckBox(name)

open class CheckBoxGroup(name: String, vals: List<Pair<String, String>>) : Filter.Group<CheckBoxFilter>(name, vals.map { CheckBoxFilter(it.first, it.second) }) {
    val values: List<String>
        get() = state.filter { it.state }.map { it.value }
}

class SortFilter :
    SelectFilter(
        "Sort by",
        arrayOf(
            "Popularity" to "POPULARITY",
            "Newest" to "NEWEST",
            "Oldest" to "OLDEST",
            "Alphabetical (A-Z)" to "ALPHABETICAL_A_Z",
            "Alphabetical (Z-A)" to "ALPHABETICAL_Z_A",
        ),
    )

class GenreFilter(entries: List<Pair<String, String>>) : CheckBoxGroup("Genres", entries)
