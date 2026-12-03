package eu.kanade.tachiyomi.multisrc.bfang

import eu.kanade.tachiyomi.source.model.Filter
import kotlinx.serialization.Serializable

@Serializable
class FilterData(
    val selects: List<SelectData>,
    val genres: List<FilterOption>,
)

@Serializable
class SelectData(
    val title: String,
    val param: String,
    val options: List<FilterOption>,
)

@Serializable
class FilterOption(
    val name: String,
    val value: String,
)

class SelectFilter(data: SelectData) : Filter.Select<String>(data.title, data.options.map { it.name }.toTypedArray()) {
    val param = data.param
    private val optionValues = data.options.map { it.value }
    val value get() = optionValues[state]
}

class GenreTriStateFilter(name: String, val id: String) : Filter.TriState(name)

class GenreFilter(genres: List<FilterOption>) :
    Filter.Group<GenreTriStateFilter>(
        "Thể loại",
        genres.map { GenreTriStateFilter(it.name, it.value) },
    )
