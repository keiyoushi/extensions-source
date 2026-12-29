package eu.kanade.tachiyomi.extension.zh.dingmanhua

import eu.kanade.tachiyomi.source.model.Filter

class SelectFilter(name: String, val key: String, private val options: List<Pair<String, String>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selected get() = options[state].second
}
