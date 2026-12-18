package eu.kanade.tachiyomi.extension.vi.khotruyen

import eu.kanade.tachiyomi.source.model.Filter

internal const val LATEST_SORT = "updated_desc"
internal const val POPULAR_SORT = "views_desc"

private val sortOptions = listOf(
    "Cập nhật mới" to LATEST_SORT,
    "Cập nhật cũ" to "updated_asc",
    "Tên A-Z" to "title_asc",
    "Tên Z-A" to "title_desc",
    "Chương mới nhất" to "chapter_desc",
    "Ít chương trước" to "chapter_asc",
    "Lượt xem cao" to POPULAR_SORT,
    "Đánh giá cao" to "rating_desc",
    "Nhiều lượt đánh giá" to "votes_desc",
)

class SortFilter :
    Filter.Select<String>(
        "Sắp xếp theo",
        sortOptions.map { it.first }.toTypedArray(),
        sortOptions.indexOfFirst { it.second == POPULAR_SORT },
    ) {
    val selected get() = sortOptions[state].second
}

class GenreCheckBox(name: String, val value: String) : Filter.CheckBox(name)

class GenreFilter(genres: List<Genre>) :
    Filter.Group<GenreCheckBox>(
        "Thể loại",
        genres.map { GenreCheckBox(it.name, it.slug) },
    ) {
    val selected get() = state.filter { it.state }.map { it.value }
}
