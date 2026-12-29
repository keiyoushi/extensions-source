package eu.kanade.tachiyomi.extension.zh.mkzhan

import eu.kanade.tachiyomi.source.model.Filter

/** The name of an option and the parameter it sets, none for "all". */
typealias Option = Pair<String, Pair<String, String>?>

class SelectFilter(name: String, private val options: List<Option>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selected get() = options[state].second
}
