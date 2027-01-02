@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.`as`.duassamarchive

import eu.kanade.tachiyomi.source.model.Filter

class CollectionFilter :
    Filter.Select<String>(
        "Collection",
        arrayOf("All", "Books", "Manuscripts"),
    ) {
    val selectedValue: String
        get() = when (state) {
            1 -> "book"
            2 -> "manuscript"
            else -> "all"
        }
}

class ArchiveFilterGroup(
    name: String,
    val filterName: String,
    val docType: String,
    values: List<String>,
) : Filter.Group<Filter.CheckBox>(
    name,
    values.map { FilterOption(it) },
)

class FilterOption(name: String) : Filter.CheckBox(name)
