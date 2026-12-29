package eu.kanade.tachiyomi.extension.vi.yuriland

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

fun getFilters(data: FilterData): FilterList = FilterList(
    buildList {
        data.selectFields.forEach { field ->
            if (field.options.isNotEmpty()) {
                add(SelectFilter(field.param, field.label, field.options))
            }
        }
        if (data.genres.isNotEmpty()) {
            add(Filter.Header("${data.genreLabel} ${data.genreHint}"))
            add(GenreFilter(data.genreLabel, data.genres))
        }
    },
)

class SelectFilter(
    val param: String,
    name: String,
    private val options: List<SelectOption>,
) : Filter.Select<String>(name, options.map { it.name }.toTypedArray()) {
    fun toUriPart(): String = options[state].value
}

class GenreFilter(
    name: String,
    genres: List<GenreOption>,
) : Filter.Group<Genre>(name, genres.map { Genre(it.name, it.id) })

class Genre(name: String, val id: Int) : Filter.TriState(name)
