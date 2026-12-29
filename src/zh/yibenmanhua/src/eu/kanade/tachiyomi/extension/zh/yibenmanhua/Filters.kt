package eu.kanade.tachiyomi.extension.zh.yibenmanhua

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(
    name: String,
    private val options: List<Pair<String, String>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selected get() = options[state].second
}

class SortFilter :
    SelectFilter(
        "排序",
        listOf(
            "推荐" to "0",
            "更新" to "3",
        ),
    )

class CategoryFilter :
    SelectFilter(
        "分类",
        listOf(
            "全部" to "0",
            "情感" to "1",
            "历史" to "2",
            "奇幻" to "3",
            "科幻" to "4",
            "悬疑" to "5",
            "搞笑" to "14",
            "短篇" to "16",
        ),
    )

class StatusFilter :
    SelectFilter(
        "进度",
        listOf(
            "全部" to "0",
            "连载中" to "1",
            "已完结" to "2",
        ),
    )

class PaymentFilter :
    SelectFilter(
        "付费",
        listOf(
            "全部" to "0",
            "免费" to "1",
            "付费" to "2",
        ),
    )
