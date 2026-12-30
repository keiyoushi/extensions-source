package eu.kanade.tachiyomi.extension.zh.kutoon

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

fun buildFilterList(data: FilterData?): FilterList {
    data ?: return FilterList()
    return FilterList(
        listOf(ChannelFilter(data.channel), TagGroup(data.tagName, data.tags)) +
            data.queries.map { QueryFilter(it.param, it.select) },
    )
}

open class OptionSelect(select: SelectData, state: Int = 0) : Filter.Select<String>(select.name, select.options.map { it.name }.toTypedArray(), state) {
    private val optionValues = select.options.map { it.value }
    val value get() = optionValues[state]
}

class ChannelFilter(select: SelectData) : OptionSelect(select)

// Sort starts on the popular list's order
class QueryFilter(val param: String, select: SelectData) : OptionSelect(select, select.options.indexOfFirst { it.value == "popular" }.coerceAtLeast(0))

class TagGroup(name: String, tags: List<SelectData>) : Filter.Group<OptionSelect>(name, tags.map(::OptionSelect)) {
    fun tag(channelIndex: Int) = state[channelIndex].value
}
