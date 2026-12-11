package eu.kanade.tachiyomi.extension.it.hentaiarchive

import eu.kanade.tachiyomi.source.model.Filter

class CategoryFilter(private val categories: List<CategoryDto>) : Filter.Select<String>("Categoria", (listOf("Tutte") + categories.map { it.name }).toTypedArray()) {
    val slug get() = if (state == 0) null else categories[state - 1].slug
}
