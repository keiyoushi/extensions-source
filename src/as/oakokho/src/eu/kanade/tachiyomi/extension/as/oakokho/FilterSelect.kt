@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.`as`.oakokho

import eu.kanade.tachiyomi.source.model.Filter

open class FilterSelect(
    name: String,
    val param: String,
    val options: List<Pair<String, String>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selectedValue: String
        get() = options[state].second
}
