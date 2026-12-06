package eu.kanade.tachiyomi.extension.en.bookwalker

import eu.kanade.tachiyomi.source.model.Filter

const val SORT_RELEVANCE = 0
const val SORT_ALPHABETICAL = 1
const val SORT_NEWEST = 2
const val SORT_UPDATED = 3
const val SORT_POPULAR = 4

class SortFilter :
    Filter.Sort(
        "Sort",
        SORTS.map { it.first }.toTypedArray(),
        Selection(0, true),
    ) {
    val sort get() = SortDto(SORTS[state?.index ?: 0].second, reverse = state?.ascending == false)

    companion object {
        private val SORTS = listOf(
            "Relevance" to SORT_RELEVANCE,
            "Popular" to SORT_POPULAR,
            "Updated Latest" to SORT_UPDATED,
            "Alphabetical" to SORT_ALPHABETICAL,
            "Newest" to SORT_NEWEST,
        )
    }
}

class GenreOption(name: String, val id: String) : Filter.TriState(name)

class GenreFilter(
    private val filterType: String,
    genres: List<FilterOptionDto>,
) : Filter.Group<GenreOption>("Genres", genres.map { GenreOption(it.name, it.id) }) {
    fun toFilterDto(): FilterDto? {
        val tags = state.mapNotNull {
            when (it.state) {
                TriState.STATE_INCLUDE -> TagFilterDto(it.id, mode = 2)
                TriState.STATE_EXCLUDE -> TagFilterDto(it.id, mode = 3)
                else -> null
            }
        }
        return tags.takeIf { it.isNotEmpty() }?.let { FilterDto(filterType, it) }
    }
}
