package eu.kanade.tachiyomi.extension.en.fropi

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl
import java.time.Year

val TYPES = listOf("Manga" to "manga", "Manhwa" to "manhwa", "Manhua" to "manhua")

val AGE_RATINGS = listOf("For all" to "all_ages", "13+" to "teen_13", "15+" to "teen_15", "16+" to "teen_16", "18+" to "mature_18", "21+" to "adult_21")

interface UrlFilter {
    fun addTo(url: HttpUrl.Builder)
}

// The site's own sort menu, "By ..." labels without the prefix
private val SORTS = listOf(
    "Novelty" to "latest",
    "Number of chapters" to "chapters",
    "Last update" to "updated",
    "Popularity" to "popularity",
    "Rating" to "rating",
    "Number of votes" to "votes",
    "Likes" to "likes",
    "Bookmarks" to "bookmarks",
    "Views" to "views",
)

class SortFilter :
    Filter.Sort("Sort", SORTS.map { it.first }.toTypedArray(), Selection(SORTS.indexOfFirst { it.second == "popularity" }, false)),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        val selection = state ?: return
        url.addQueryParameter("sort", SORTS[selection.index].second)
        if (selection.ascending) url.addQueryParameter("dir", "asc")
    }
}

class TriStateOption(name: String, val value: String) : Filter.TriState(name)

open class TriStateGroup(
    name: String,
    private val includeParam: String,
    private val excludeParam: String,
    options: List<Pair<String, String>>,
) : Filter.Group<TriStateOption>(name, options.map { (label, value) -> TriStateOption(label, value) }),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        state.filter(TriStateOption::isIncluded).map(TriStateOption::value).takeIf { it.isNotEmpty() }?.let {
            url.addQueryParameter(includeParam, it.joinToString())
        }
        state.filter(TriStateOption::isExcluded).map(TriStateOption::value).takeIf { it.isNotEmpty() }?.let {
            url.addQueryParameter(excludeParam, it.joinToString())
        }
    }
}

class GenreFilter(genres: List<String>) : TriStateGroup("Genres", "genre", "excludeGenre", genres.map { it to it })

class TypeFilter : TriStateGroup("Type", "type", "excludeType", TYPES)

class CheckBoxOption(name: String, val value: String) : Filter.CheckBox(name)

open class CheckBoxGroup(
    name: String,
    private val param: String,
    options: List<Pair<String, String>>,
) : Filter.Group<CheckBoxOption>(name, options.map { (label, value) -> CheckBoxOption(label, value) }),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        state.filter(CheckBoxOption::state).map(CheckBoxOption::value).takeIf { it.isNotEmpty() }?.let {
            url.addQueryParameter(param, it.joinToString())
        }
    }
}

class StatusFilter : CheckBoxGroup("Status", "status", listOf("Ongoing" to "ongoing", "Completed" to "completed", "On hiatus" to "hiatus", "Cancelled" to "cancelled"))

class AgeRatingFilter : CheckBoxGroup("Age rating", "ageRating", AGE_RATINGS)

private val YEARS = (Year.now().value downTo 1950)

class YearFilter :
    Filter.Select<String>("Release year", arrayOf("Any year") + YEARS.map { it.toString() }),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        if (state > 0) url.addQueryParameter("year", values[state])
    }
}

class RatingFilter :
    Filter.Select<String>("Minimum rating", arrayOf("Any", "5+", "6+", "7+", "8+", "9+")),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        // The 5+ … 9+ labels sit at state 1…5
        if (state > 0) url.addQueryParameter("minRating", (state + 4).toString())
    }
}

class NumberFilter(name: String, private val param: String) :
    Filter.Text(name),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        state.trim().toIntOrNull()?.let { url.addQueryParameter(param, it.toString()) }
    }
}
