package eu.kanade.tachiyomi.extension.zh.wmanhua

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import okhttp3.HttpUrl

fun getFilters(tags: List<TagDto>?) = FilterList(
    listOfNotNull(
        SelectFilter("分类", "category", listOf("日本漫画" to "1", "韩国漫画" to "2", "大陆漫画" to "3", "港台漫画" to "4")),
        tags?.let { SelectFilter("标签", "tag", it.map { tag -> tag.name to tag.id }) },
        SelectFilter("进度", "status", listOf("连载中" to "1", "已完结" to "2")),
        OrderFilter(),
    ),
)

interface UrlFilter {
    fun addTo(url: HttpUrl.Builder)
}

class SelectFilter(name: String, private val param: String, private val options: List<Pair<String, String>>) :
    Filter.Select<String>(name, arrayOf("全部") + options.map { it.first }),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        if (state > 0) url.addQueryParameter(param, options[state - 1].second)
    }
}

class OrderFilter :
    Filter.Sort("排序", arrayOf("更新时间"), Selection(0, false)),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        url.addQueryParameter("order", if (state!!.ascending) "asc" else "desc")
    }
}
