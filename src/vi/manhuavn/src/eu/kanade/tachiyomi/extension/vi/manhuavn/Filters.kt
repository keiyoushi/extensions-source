package eu.kanade.tachiyomi.extension.vi.manhuavn

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(
    name: String,
    private val options: List<Pair<String, String>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val value: String get() = options[state].second
}

class SortFilter :
    SelectFilter(
        "Sắp xếp",
        listOf(
            "Lượt xem" to "1",
            "Mới cập nhật" to "2",
            "Truyện mới ra" to "0",
        ),
    )

class StatusFilter :
    SelectFilter(
        "Tình trạng",
        listOf(
            "Tất cả" to "0",
            "Đang tiến hành" to "1",
            "Đã hoàn thành" to "2",
        ),
    )

class GenreFilter(genres: Map<String, String>) : Filter.Group<GenreOption>("Thể loại", genres.map { GenreOption(it.key, it.value) }) {
    val selected: List<String> get() = state.filter { it.state }.map { it.id }
}

class GenreOption(name: String, val id: String) : Filter.CheckBox(name)
