package eu.kanade.tachiyomi.extension.en.batcave

import eu.kanade.tachiyomi.source.model.Filter
import java.util.Calendar

interface UrlPartFilter {
    fun addFilterToUrl(url: StringBuilder)
}

class CheckBoxItem(name: String, val value: Int) : Filter.CheckBox(name)

open class CheckBoxFilter(
    name: String,
    private val queryParameter: String,
    values: List<Pair<String, Int>>,
) : Filter.Group<CheckBoxItem>(
    name,
    values.map { CheckBoxItem(it.first, it.second) },
),
    UrlPartFilter {

    override fun addFilterToUrl(url: StringBuilder) {
        val checked = state.filter { it.state }
        if (checked.isEmpty()) return

        val checkedStr = checked.joinToString(",") { it.value.toString() }
        url.append(queryParameter).append("=").append(checkedStr).append("/")
    }
}

class PublisherFilter(values: List<Pair<String, Int>>) :
    Filter.Group<CheckBoxFilter>(
        "Publisher",
        values.groupBy { (name, _) ->
            val c = name.firstOrNull()?.uppercase()

            when {
                c == null || c !in "A".."Z" -> "0-9"
                else -> c
            }
        }.map { (letter, chunk) ->
            CheckBoxFilter(letter, "", chunk)
        },
    ),
    UrlPartFilter {

    override fun addFilterToUrl(url: StringBuilder) {
        val selected = state.flatMap { child ->
            child.state.filter { it.state }.map { it.value }
        }
        if (selected.isEmpty()) return
        url.append("p=").append(selected.joinToString(",")).append("/")
    }
}

class GenreFilter(values: List<Pair<String, Int>>) : CheckBoxFilter("Genre", "g", values)

class AgeRatingFilter(values: List<Pair<String, Int>>) : CheckBoxFilter("Age rating", "adult", values)

class TextBox(name: String) : Filter.Text(name)

// Comics are listed ahead of their release year
val maxYear get() = Calendar.getInstance().get(Calendar.YEAR) + 1

class YearFilter :
    Filter.Group<TextBox>(
        "Year of Issue",
        listOf(
            TextBox("from"),
            TextBox("to"),
        ),
    ),
    UrlPartFilter {

    override fun addFilterToUrl(url: StringBuilder) {
        val fromStr = state[0].state
        if (fromStr.isNotBlank()) {
            val from = fromStr.toIntOrNull() ?: throw Exception("year must be number")
            require(from in 1929..maxYear) { "invalid start year (must be between 1929 and $maxYear)" }
            url.append("y[from]=").append(from).append("/")
        }

        val toStr = state[1].state
        if (toStr.isNotBlank()) {
            val to = toStr.toIntOrNull() ?: throw Exception("year must be number")
            require(to in 1929..maxYear) { "invalid end year (must be between 1929 and $maxYear)" }
            url.append("y[to]=").append(to).append("/")
        }
    }
}

class SortFilter :
    Filter.Sort(
        "Sort",
        sorts.map { it.first }.toTypedArray(),
        Selection(2, false),
    ) {
    fun getSort() = sorts[state?.index ?: 0].second
    fun getDirection() = if (state?.ascending != false) "asc" else "desc"
}

private val sorts = listOf(
    "Date" to "date",
    "Date of change" to "editdate",
    "Rating" to "rating",
    "Read" to "news_read",
    "Comments" to "comm_num",
    "Title" to "title",
)
