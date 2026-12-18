package eu.kanade.tachiyomi.extension.vi.cuutruyenmoe

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

fun getFilters(genres: List<GenreOption>?): FilterList = FilterList(
    buildList {
        add(SortFilter())
        genres?.let { add(GenreFilter(it.map { genre -> Genre(genre.name, genre.id) })) }
    },
)

class SortFilter :
    UriPartFilter(
        "Sắp xếp",
        arrayOf(
            "Mới cập nhật" to "-updated_at",
            "Mới nhất" to "-created_at",
            "Cũ nhất" to "created_at",
            "Xem nhiều" to "-views",
            "A-Z" to "name",
            "Z-A" to "-name",
        ),
    )

class Genre(name: String, val id: String) : Filter.CheckBox(name)

class GenreFilter(genres: List<Genre>) : Filter.Group<Genre>("Thể loại", genres)

open class UriPartFilter(
    displayName: String,
    private val vals: Array<Pair<String, String>>,
) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
    fun toUriPart() = vals[state].second
}
