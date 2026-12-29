package eu.kanade.tachiyomi.extension.ko.blacktoon

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

interface ListFilter {
    fun applyFilter(list: List<SeriesItem>): List<SeriesItem>
}

class TriFilter(name: String, val id: Int) : Filter.TriState(name)

class TagFilter :
    Filter.Group<TriFilter>("장르", tagsMap.map { TriFilter(it.value, it.key) }),
    ListFilter {
    override fun applyFilter(list: List<SeriesItem>): List<SeriesItem> {
        val included = state.filter { it.isIncluded() }.map { it.id }
        val excluded = state.filter { it.isExcluded() }.map { it.id }
        if (included.isEmpty() && excluded.isEmpty()) return list
        return list.filter { series ->
            val tags = series.tag
            tags.containsAll(included) && excluded.none { it in tags }
        }
    }
}

abstract class SelectFilter(
    name: String,
    private val options: List<Pair<Int, String>>,
    state: Int = 0,
) : Filter.Select<String>(
    name,
    options.map { it.second }.toTypedArray(),
    state,
),
    ListFilter {

    val selected get() = options[state].first
}

class PlatformFilter : SelectFilter("플랫폼", listOf(ALL) + platformsMap.toList()) {
    override fun applyFilter(list: List<SeriesItem>): List<SeriesItem> = list.filter { selected == ALL.first || it.platform == selected }
}

class PublishDayFilter : SelectFilter("연재일", listOf(ALL) + publishDayMap.toList()) {
    override fun applyFilter(list: List<SeriesItem>): List<SeriesItem> = list.filter { selected == ALL.first || it.publishDay == selected }
}

class Status : SelectFilter("연재 상태", listOf(ALL, 1 to "연재", 0 to "완결")) {
    override fun applyFilter(list: List<SeriesItem>): List<SeriesItem> = list.filter { selected == ALL.first || it.isCompleted == (selected == 0) }
}

class Order(state: Int = LATEST) : SelectFilter("정렬", listOf(LATEST to "최신순", POPULAR to "인기순"), state) {
    override fun applyFilter(list: List<SeriesItem>): List<SeriesItem> = when (selected) {
        LATEST -> list.sortedByDescending { it.updatedAt }
        else -> list.sortedByDescending { it.views }
    }

    companion object {
        const val LATEST = 0
        const val POPULAR = 1
    }
}

private val ALL = -1 to "전체"

fun getFilters() = FilterList(
    Order(),
    Status(),
    PlatformFilter(),
    PublishDayFilter(),
    TagFilter(),
)
