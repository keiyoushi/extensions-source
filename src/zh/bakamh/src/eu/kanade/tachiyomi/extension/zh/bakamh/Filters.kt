package eu.kanade.tachiyomi.extension.zh.bakamh

import eu.kanade.tachiyomi.multisrc.madara.GenreRoute
import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(name: String, private val options: List<Pair<String, String>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    fun value() = options[state].second
}

class SortFilter :
    SelectFilter(
        "排序方式",
        listOf("相关性" to "", "最近更新" to "latest", "评分" to "rating", "浏览最多" to "views", "新上架" to "new-manga"),
    )

class GenreOption(name: String, val slug: String) : Filter.CheckBox(name)

class GenreFilter(genres: List<GenreRoute>) : Filter.Group<GenreOption>("分类", genres.map { GenreOption(it.name, it.slug) })

class GenreConditionFilter : SelectFilter("分类条件", listOf("或（包含所选类型之一）" to "", "AND（包含所有选定的类型）" to "1"))

class AuthorFilter : Filter.Text("作者")

class StatusOption(name: String, val value: String) : Filter.CheckBox(name)

class StatusFilter :
    Filter.Group<StatusOption>(
        "状态",
        listOf("连载中" to "on-going", "完结" to "end", "停刊" to "canceled", "休刊" to "on-hold", "即将推出" to "upcoming").map { StatusOption(it.first, it.second) },
    )

class TagFilter : Filter.Text("标签")

class TagConditionFilter : SelectFilter("标签条件", listOf("AND（全部具备）" to "and", "OR（具备其一）" to "or"))
