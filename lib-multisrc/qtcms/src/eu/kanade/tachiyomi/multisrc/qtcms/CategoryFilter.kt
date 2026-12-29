package eu.kanade.tachiyomi.multisrc.qtcms

import eu.kanade.tachiyomi.source.model.Filter

class CategoryFilter(private val categories: List<Pair<String, String>>) : Filter.Select<String>("分类", arrayOf("全部分类") + categories.map { it.first }) {
    val slug get() = categories.getOrNull(state - 1)?.second
}
