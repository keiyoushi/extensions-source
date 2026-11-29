package eu.kanade.tachiyomi.extension.zh.rehanman

import eu.kanade.tachiyomi.source.model.Filter

class GenreFilter(private val genres: List<Genre>) :
    Filter.Select<String>(
        "分类",
        (listOf("全部") + genres.map { it.name }).toTypedArray(),
    ) {
    val uid: String? get() = genres.getOrNull(state - 1)?.uid
}
