package eu.kanade.tachiyomi.extension.en.ndli

import eu.kanade.tachiyomi.source.model.Filter

class FilterSelect(
    name: String,
    val options: List<Pair<String, String>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selectedValue: String
        get() = options[state].second
}
