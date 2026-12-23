package eu.kanade.tachiyomi.extension.all.dokibl

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.serialization.Serializable
import org.jsoup.nodes.Element

@Serializable
class FilterData(
    private val genreLabel: String,
    private val genres: List<FilterOption>,
    private val selects: List<SelectData>,
    private val minChaptersLabel: String,
) {
    fun toFilterList() = FilterList(
        listOf(GenreFilter(genreLabel, genres)) +
            selects.map(::SelectFilter) +
            MinChaptersFilter(minChaptersLabel),
    )
}

@Serializable
class SelectData(
    val label: String,
    val parameter: String,
    val options: List<FilterOption>,
)

@Serializable
class FilterOption(
    val name: String,
    val value: String,
)

fun Element.toFilterData(): FilterData {
    val genreLabel = selectFirst(".filter-label b")!!.text()
    return FilterData(
        genreLabel = genreLabel,
        genres = select("[data-tri=g] button").map { FilterOption(it.text(), it.attr("data-v")) },
        selects = select("select").map { select ->
            SelectData(
                // The all/any choice sits under the genre heading, without a label of its own
                label = select.closest("label")?.ownText() ?: genreLabel,
                parameter = select.attr("name"),
                options = select.select("option").map { FilterOption(it.text(), it.attr("value")) },
            )
        },
        minChaptersLabel = selectFirst("label:has([name=min_ch])")!!.ownText(),
    )
}

interface UrlFilter {
    fun toParameters(): Map<String, String>
}

class SelectFilter(private val data: SelectData) :
    Filter.Select<String>(data.label, data.options.map { it.name }.toTypedArray()),
    UrlFilter {
    // The first option is the site's default
    override fun toParameters() = if (state == 0) emptyMap() else mapOf(data.parameter to data.options[state].value)
}

class MinChaptersFilter(label: String) :
    Filter.Text(label),
    UrlFilter {
    override fun toParameters() = mapOf("min_ch" to state)
}

class GenreOption(name: String, val slug: String) : Filter.TriState(name)

class GenreFilter(label: String, genres: List<FilterOption>) :
    Filter.Group<GenreOption>(label, genres.map { GenreOption(it.name, it.value) }),
    UrlFilter {
    override fun toParameters() = mapOf(
        "g" to state.filter { it.isIncluded() }.joinToString(",") { it.slug },
        "xg" to state.filter { it.isExcluded() }.joinToString(",") { it.slug },
    )
}
