package eu.kanade.tachiyomi.extension.pt.acervoeremita

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

class SortFilter(index: Int = POPULAR) : Filter.Sort("Ordenar por", OPTIONS.map { it.first }.toTypedArray(), Selection(index, false)) {

    fun addTo(url: HttpUrl.Builder) {
        val (index, isAscending) = state!!
        url.addQueryParameter("sort", OPTIONS[index].second)
        url.addQueryParameter("dir", if (isAscending) "asc" else "desc")
    }

    companion object {
        private const val POPULAR = 0
        const val LATEST = 1

        private val OPTIONS = listOf(
            "Relevância" to "relevance",
            "Lançamento" to "release",
        )
    }
}

class CategoryFilter(categories: List<CategoryDto>) : Filter.Group<CategoryFilter.Category>("Categorias", categories.map { Category(it.name, it.slug) }) {

    fun addTo(url: HttpUrl.Builder) = state.forEach {
        when {
            it.isIncluded() -> url.addQueryParameter("categories", it.slug)
            it.isExcluded() -> url.addQueryParameter("excluded_categories", it.slug)
        }
    }

    class Category(name: String, val slug: String) : Filter.TriState(name)
}
