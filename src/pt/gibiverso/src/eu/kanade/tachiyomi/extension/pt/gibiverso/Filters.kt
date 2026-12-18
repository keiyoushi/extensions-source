package eu.kanade.tachiyomi.extension.pt.gibiverso

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(name: String, private val options: List<Pair<String, String>>) : Filter.Select<String>(name, (listOf("Todos") + options.map { it.first }).toTypedArray()) {
    val value: String? get() = if (state == 0) null else options[state - 1].second
}

class CategoryFilter(options: List<Pair<String, String>>) : SelectFilter("Categoria", options)

class GenreFilter(options: List<Pair<String, String>>) : SelectFilter("Gênero", options)

class PublisherFilter(options: List<Pair<String, String>>) : SelectFilter("Editora", options)

class FollowingFilter : Filter.CheckBox("Somente séries seguidas")
