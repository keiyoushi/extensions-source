package eu.kanade.tachiyomi.extension.en.cyrisia

import eu.kanade.tachiyomi.source.model.Filter

interface ComicFilter {
    fun matches(comic: Comic): Boolean
}

class SortFilter(index: Int = POPULAR) : Filter.Sort("Sort by", OPTIONS.map { it.first }.toTypedArray(), Selection(index, false)) {
    val comparator: Comparator<Comic>
        get() {
            val (index, isAscending) = state!!
            val comparator = OPTIONS[index].second
            return if (isAscending) comparator else comparator.reversed()
        }

    companion object {
        private const val POPULAR = 0
        const val LATEST = 4

        private val OPTIONS = listOf<Pair<String, Comparator<Comic>>>(
            "Popularity" to compareByDescending { it.rank },
            "Views this week" to compareBy { it.series.weeklyViews },
            "Views" to compareBy { it.series.views },
            "Bookmarks" to compareBy { it.series.favorites },
            "Last update" to compareBy { it.series.updated },
            "Chapters" to compareBy { it.series.count },
            "Title" to compareBy(String.CASE_INSENSITIVE_ORDER) { it.series.title },
        )
    }
}

class StatusFilter :
    Filter.Select<String>("Status", arrayOf("Any", "Ongoing", "Completed")),
    ComicFilter {
    override fun matches(comic: Comic) = state == 0 || comic.hasStatus(values[state])
}

class GenreFilter(genres: List<String>) :
    Filter.Group<GenreFilter.Genre>("Genres", genres.map(::Genre)),
    ComicFilter {
    override fun matches(comic: Comic) = state.all { it.isIgnored() || it.isIncluded() == comic.hasGenre(it.name) }

    class Genre(name: String) : TriState(name)
}
