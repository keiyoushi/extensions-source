package eu.kanade.tachiyomi.extension.en.luminaretranslations

import eu.kanade.tachiyomi.source.model.Filter
import java.text.Collator
import java.util.Locale

class SortFilter(index: Int = 0) : Filter.Sort("Sort", SORTS.map { it.first }.toTypedArray(), Selection(index, false)) {
    val comparator get() = SORTS[state?.index ?: 0].second

    companion object {
        private val collator = Collator.getInstance(Locale.ENGLISH)

        private val SORTS = listOf<Pair<String, Comparator<SeriesCard>>>(
            "Latest" to compareByDescending { it.updated },
            "Popular" to compareByDescending { it.views },
            "Rating" to compareByDescending<SeriesCard> { it.rating }.thenByDescending { it.ratings },
            "A-Z" to compareByDescending(collator) { it.title },
        )

        const val POPULAR = 1
    }
}

class CheckBoxOption(name: String, val slug: String) : Filter.CheckBox(name)

open class OptionGroupFilter(name: String, options: List<FilterOption>) : Filter.Group<CheckBoxOption>(name, options.map { CheckBoxOption(it.name, it.slug) }) {
    val selected get() = state.filter { it.state }.map { it.slug }
}

class GenreFilter(name: String, options: List<FilterOption>) : OptionGroupFilter(name, options)

class TagFilter(options: List<FilterOption>) : OptionGroupFilter("Tags", options)

class MatchFilter : Filter.Select<String>("Show series with", arrayOf("All picked", "Any picked")) {
    val matchAll get() = state == 0
}

open class OptionSelectFilter(name: String, any: String, options: List<FilterOption>) : Filter.Select<String>(name, arrayOf(any) + options.map { it.name }) {
    private val slugs = listOf(null) + options.map { it.slug }
    val selected get() = slugs[state]
}

class StatusFilter(options: List<FilterOption>) : OptionSelectFilter("Status", "Any", options)

class AuthorFilter(options: List<FilterOption>) : OptionSelectFilter("Author", "Any author", options)

class ArtistFilter(options: List<FilterOption>) : OptionSelectFilter("Artist", "Any artist", options)
