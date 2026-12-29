package eu.kanade.tachiyomi.extension.ko.mcomics

import eu.kanade.tachiyomi.source.model.Filter

open class OptionFilter(
    name: String,
    private val options: List<Pair<String, String>>,
    state: Int = 0,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray(), state) {
    val selected get() = options[state].second
}

class TypeFilter :
    OptionFilter(
        "종류",
        listOf(
            "전체" to "A",
            "웹툰" to "C",
            "만화" to "CA",
        ),
    )

class SortFilter(state: Int = 0) :
    OptionFilter(
        "정렬",
        listOf(
            "인기순" to "P",
            "업데이트순" to "U",
        ),
        state,
    ) {
    companion object {
        const val LATEST = 1
    }
}

class CompletedFilter : Filter.CheckBox("완결만 보기")

class TagBox(name: String, val id: Int) : Filter.CheckBox(name)

class TagFilter(group: TagGroupDto) : Filter.Group<TagBox>(group.name, group.tags.map { TagBox(it.name, it.id) }) {
    val selected get() = state.filter { it.state }.map { it.id }
}
