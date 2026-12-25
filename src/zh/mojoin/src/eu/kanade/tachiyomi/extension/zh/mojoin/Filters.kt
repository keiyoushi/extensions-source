package eu.kanade.tachiyomi.extension.zh.mojoin

import eu.kanade.tachiyomi.source.model.Filter

class GenreFilter(private val genres: List<Pair<String, String>>) : Filter.Select<String>("分類", arrayOf("全部") + genres.map { it.first }) {
    val selected get() = genres.getOrNull(state - 1)?.second
}

class CompletedFilter : Filter.CheckBox("已完結")
