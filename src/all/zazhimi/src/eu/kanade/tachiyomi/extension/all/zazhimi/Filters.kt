package eu.kanade.tachiyomi.extension.all.zazhimi

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(name: String, private val options: List<Pair<String, String>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val value get() = options[state].second
}

val CATEGORIES = listOf(
    "女装服饰" to "6",
    "美妆美发" to "8",
    "时尚男士" to "9",
    "娱乐明星" to "10",
    "手工制作" to "127",
    "居家生活" to "168",
)

class CategoryFilter : SelectFilter("分类", CATEGORIES)

class BrandFilter(brands: List<Pair<String, String>>) : SelectFilter("品牌", listOf("全部" to "") + brands)
