package eu.kanade.tachiyomi.extension.all.gelbooru

import eu.kanade.tachiyomi.source.model.Filter

class TypeFilter : Filter.Select<String>("Type", arrayOf("Posts", "Artists")) {
    val isArtists get() = state == 1
}

class SortFilter :
    TagFilter(
        "Sort",
        "Newest" to null,
        "Oldest" to "sort:id:asc",
        "Score" to SORT_SCORE,
        "Recently updated" to "sort:updated:desc",
    )

class RatingFilter :
    TagFilter(
        "Rating",
        "All" to null,
        "General" to "rating:general",
        "Sensitive" to "rating:sensitive",
        "Questionable" to "rating:questionable",
        "Explicit" to "rating:explicit",
    )

abstract class TagFilter(name: String, vararg options: Pair<String, String?>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    private val tags = options.map { it.second }

    val tag get() = tags[state]
}

const val SORT_SCORE = "sort:score:desc"
