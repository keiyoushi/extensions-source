@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.`as`.assamarchive

import eu.kanade.tachiyomi.source.model.Filter

class FilterSelect(
    name: String,
    values: List<String>,
) : Filter.Select<String>(
    name,
    (listOf("Any") + values).toTypedArray(),
) {
    val selectedValue: String
        get() = if (state == 0) "" else values[state]
}
