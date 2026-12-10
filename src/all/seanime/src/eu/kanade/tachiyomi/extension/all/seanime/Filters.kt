package eu.kanade.tachiyomi.extension.all.seanime

import eu.kanade.tachiyomi.source.model.Filter
import java.time.Year

open class OptionSelect(name: String, private val options: List<Pair<String, String?>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val value get() = options[state].second
}

// The library's lists, or AniList's whole catalog as the site's search page has it
class ListFilter :
    OptionSelect(
        "List",
        listOf(
            "All manga (AniList)" to null,
            "Library" to LIBRARY,
            "Reading" to "CURRENT",
            "Planning" to "PLANNING",
            "Completed" to "COMPLETED",
            "Paused" to "PAUSED",
            "Dropped" to "DROPPED",
        ),
    )

class SortFilter :
    OptionSelect(
        "Sort",
        listOf(
            "Highest score" to SORT_SCORE,
            "Trending" to "TRENDING_DESC",
            "Release date" to SORT_RELEASE,
            "Most popular" to "POPULARITY_DESC",
            "Number of chapters" to "CHAPTERS_DESC",
        ),
    )

class FormatFilter : OptionSelect("Format", listOf("Any" to null) + listOf("MANGA", "ONE_SHOT").map { FORMATS[it]!! to it })

class StatusFilter :
    OptionSelect(
        "Status",
        listOf(
            "Any" to null,
            "Finished" to "FINISHED",
            "Releasing" to "RELEASING",
            "Upcoming" to STATUS_UPCOMING,
            "Hiatus" to "HIATUS",
            "Cancelled" to "CANCELLED",
        ),
    )

class CountryFilter : OptionSelect("Country", listOf("Any" to null) + COUNTRIES.map { (code, name) -> name to code })

class YearFilter : OptionSelect("Year", listOf("Any" to null) + (Year.now().value + 1 downTo FIRST_YEAR).map { "$it" to "$it" })

class AdultFilter : Filter.CheckBox("Adult")

class GenreCheckBox(name: String) : Filter.CheckBox(name)

class GenreFilter : Filter.Group<GenreCheckBox>("Genres", GENRES.map(::GenreCheckBox)) {
    val selected get() = state.filter { it.state }.map { it.name }
}

class TagFilter : Filter.Text("Tags") {
    val selected get() = state.split(',').map { it.trim() }.filter { it.isNotEmpty() }
}

class TagHint : Filter.Header("Tags as on AniList, separated by commas")

const val LIBRARY = "LIBRARY"

const val SORT_SCORE = "SCORE_DESC"
const val SORT_RELEASE = "START_DATE_DESC"
const val STATUS_UPCOMING = "NOT_YET_RELEASED"

val FORMATS = mapOf("MANGA" to "Manga", "ONE_SHOT" to "One Shot", "NOVEL" to "Light Novel")

val COUNTRIES = mapOf("JP" to "Japan", "KR" to "South Korea", "CN" to "China", "TW" to "Taiwan")

private const val FIRST_YEAR = 1940

private val GENRES = listOf(
    "Action", "Adventure", "Comedy", "Drama", "Ecchi", "Fantasy", "Horror", "Mahou Shoujo", "Mecha", "Music",
    "Mystery", "Psychological", "Romance", "Sci-Fi", "Slice of Life", "Sports", "Supernatural", "Thriller",
)
