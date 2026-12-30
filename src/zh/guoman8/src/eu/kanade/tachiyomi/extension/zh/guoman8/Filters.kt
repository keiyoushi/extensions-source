package eu.kanade.tachiyomi.extension.zh.guoman8

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

class SelectFilter(name: String, private val options: List<Pair<String, String>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selected get() = options[state].second
}

fun getFilters(groups: List<Pair<String, List<Pair<String, String>>>>?) = FilterList(
    listOf(Filter.Header("关键词搜索时不使用筛选")) +
        groups.orEmpty().map { (name, options) -> SelectFilter(name, listOf("全部" to "") + options) } +
        SelectFilter("排序", SORTS),
)

private val SORTS = listOf(
    "人气最旺" to "order-hits",
    "最近更新" to "order-addtime",
    "最新发布" to "order-id",
    "评分最高" to "order-gold",
)
