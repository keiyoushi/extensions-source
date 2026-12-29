package eu.kanade.tachiyomi.multisrc.qwikkomik

import eu.kanade.tachiyomi.source.model.Filter

class RouteFilter(name: String, private val options: List<Pair<String, String>>) : Filter.Select<String>(name, arrayOf("All") + options.map { it.first }) {

    /** Route of the chosen option, null for "All". */
    val route get() = options.getOrNull(state - 1)?.second
}
