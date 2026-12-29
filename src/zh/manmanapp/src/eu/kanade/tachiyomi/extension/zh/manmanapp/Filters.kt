package eu.kanade.tachiyomi.extension.zh.manmanapp

import eu.kanade.tachiyomi.source.model.Filter

abstract class ParameterFilter(
    name: String,
    private val key: String,
    private val options: List<Pair<String, String>>,
    state: Int = 0,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray(), state) {
    val parameter get() = key to options[state].second
}

class SortFilter(state: Int = POPULAR) : ParameterFilter("排序", "sort", listOf("推荐" to "1", "热门" to "2", "最新上架" to "3"), state) {
    companion object {
        private const val POPULAR = 1
        const val NEWEST = 2
    }
}

class CategoryFilter(categories: List<CategoryDto>) : ParameterFilter("分类", "cate_id", listOf("全部" to "0") + categories.map { it.name to it.id.toString() })

class PaymentFilter : ParameterFilter("付费", "pay_type", listOf("全部" to "-1", "免费" to "0", "付费" to "1"))

class StatusFilter : ParameterFilter("状态", "status", listOf("全部" to "0", "连载中" to "2", "已完结" to "3"))
