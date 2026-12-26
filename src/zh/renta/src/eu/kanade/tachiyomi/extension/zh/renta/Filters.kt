package eu.kanade.tachiyomi.extension.zh.renta

import eu.kanade.tachiyomi.source.model.Filter

class SortFilter : Filter.Select<String>("排序", SORTS.map { it.first }.toTypedArray()) {
    val value get() = SORTS[state].second
}

class PublisherFilter(private val publishers: List<String>) : Filter.Select<String>("出版社", (listOf("全部") + publishers).toTypedArray()) {
    val value get() = publishers.getOrNull(state - 1).orEmpty()
}

class VerticalFilter : Filter.CheckBox("只看直條式漫畫")

class Option<T>(name: String, val value: T) : Filter.CheckBox(name)

open class OptionGroup<T>(name: String, options: List<Pair<String, T>>) : Filter.Group<Option<T>>(name, options.map { Option(it.first, it.second) }) {
    val selected get() = state.filter { it.state }.map { it.value }
}

class PriceFilter(freeOnly: Boolean) : OptionGroup<String>("價格", listOf("免費" to FREE, "特價" to "discount")) {
    init {
        state.first().state = freeOnly
    }
}

class StatusFilter : OptionGroup<String>("狀態", STATUSES.keys.map { it to it })

class AgeFilter : OptionGroup<Int>("年齡", listOf("普遍級" to 0, "限制級" to 1))

class CategoryFilter(categories: List<String>) : OptionGroup<String>("分類", categories.map { it to it })

class TagFilter(name: String, tags: List<String>) : OptionGroup<String>(name, tags.map { it to it })

const val FREE = "free"

val BEST_SELLING = mapOf("sales" to "desc")
val NEWEST = mapOf("latest_published_release" to "desc")

private val SORTS = listOf(
    "綜合評價" to mapOf("_score" to "desc"),
    "更新時間：新→舊" to NEWEST,
    "更新時間：舊→新" to mapOf("latest_published_release" to "asc"),
    "銷量：高→低" to BEST_SELLING,
    "銷量：低→高" to mapOf("sales" to "asc"),
)
