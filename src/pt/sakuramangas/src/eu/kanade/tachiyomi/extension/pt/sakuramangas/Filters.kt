package eu.kanade.tachiyomi.extension.pt.sakuramangas

import eu.kanade.tachiyomi.source.model.Filter

private class Sort(val name: String, val descending: String, val ascending: String)

private val SORTS = listOf(
    Sort("Leituras", "3", "6"),
    Sort("Favoritos", "1", "4"),
    Sort("Nota", "2", "5"),
)

class SortFilter : Filter.Sort("Ordenar por", SORTS.map { it.name }.toTypedArray(), Selection(0, false)) {
    val value get() = SORTS[state!!.index].let { if (state!!.ascending) it.ascending else it.descending }
}

abstract class ChoiceFilter(name: String, all: String, vararg choices: String) : Filter.Select<String>(name, arrayOf(all, *choices)) {
    val value get() = if (state == 0) "" else values[state]
}

class DemographyFilter : ChoiceFilter("Demografia", "Todas", "Shounen", "Shoujo", "Seinen", "Josei")

class ClassificationFilter : ChoiceFilter("Classificação", "Todas", "Livre", "Sugestivo", "Erótico", "Pornográfico")

class StatusFilter : ChoiceFilter("Status", "Todos", "Em andamento", "Concluído", "Finalizado")

class AuthorFilter : Filter.Text("Autor")

class Tag(name: String) : Filter.TriState(name)

class TagFilter(name: String, tags: List<String>) : Filter.Group<Tag>(name, tags.map(::Tag))
