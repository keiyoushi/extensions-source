package eu.kanade.tachiyomi.extension.all.twitter

import eu.kanade.tachiyomi.source.model.Filter

class SearchFilter :
    SelectFilter(
        "Search in",
        arrayOf(
            "Accounts" to "People",
        ),
    )

open class SelectFilter(displayName: String, private val vals: Array<Pair<String, String>>) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
    val value: String
        get() = vals[state].second
}
