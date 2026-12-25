package eu.kanade.tachiyomi.multisrc.lezhincomics

import eu.kanade.tachiyomi.source.model.Filter

/** A list of the site: the `content-list` route it comes from and the parameters that pick it. */
class SiteList(val path: String, vararg val params: Pair<String, String>)

open class SelectFilter<T>(name: String, private val options: List<Pair<String, T>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selected get() = options[state].second
}

class ListFilter(name: String, lists: List<Pair<String, SiteList>>) : SelectFilter<SiteList>(name, lists)

class GenreFilter(name: String, genres: List<Pair<String, String>>) : SelectFilter<String>(name, genres)

class CompletedFilter(name: String) : Filter.CheckBox(name)
