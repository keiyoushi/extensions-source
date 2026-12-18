package eu.kanade.tachiyomi.extension.zh.huakacomic

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(name: String, private val options: List<Pair<String, String?>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val value get() = options[state].second
}

class SortFilter :
    SelectFilter(
        "排序",
        listOf(
            "相关度" to null,
            "最近更新" to "latest",
            "最多阅读" to "most_read",
            "最多收藏" to "most_bookmarked",
            "最多点赞" to "most_liked",
        ),
    )

class StatusFilter :
    SelectFilter(
        "连载状态",
        listOf(
            "全部" to null,
            "连载中" to "false",
            "完结" to "true",
        ),
    )

class CheckBoxOption(name: String, val value: String) : Filter.CheckBox(name)

open class CheckBoxGroup(name: String, options: List<Pair<String, String>>) : Filter.Group<CheckBoxOption>(name, options.map { CheckBoxOption(it.first, it.second) }) {
    val checked get() = state.filter { it.state }.map { it.value }
}

class CategoryFilter(categories: List<String>) : CheckBoxGroup("分类", categories.map { it to it })

class LanguageFilter : CheckBoxGroup("语言", LANGUAGES.map { (code, name) -> name to code })

val LANGUAGES = mapOf(
    "zh_cn" to "简体中文",
    "zh_tw" to "繁体中文",
    "ja" to "日语",
    "ko" to "韩语",
    "en" to "英语",
    "other" to "其他",
)

class TagFilter : TextFilter("标签（逗号分隔）")

class TeamFilter : TextFilter("汉化组（逗号分隔）")

open class TextFilter(name: String) : Filter.Text(name) {
    val values get() = state.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
}
