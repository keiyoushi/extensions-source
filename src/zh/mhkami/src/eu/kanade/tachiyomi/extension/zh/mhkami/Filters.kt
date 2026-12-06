package eu.kanade.tachiyomi.extension.zh.mhkami

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(
    name: String,
    private val options: List<Pair<String, String>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selected get() = options[state].second
}

class StatusFilter :
    SelectFilter(
        "进度",
        listOf(
            "全部" to "3",
            "连载中" to "4",
            "已完结" to "1",
        ),
    )

class AreaFilter :
    SelectFilter(
        "地区",
        listOf(
            "全部" to "9",
            "日漫" to "1",
            "港台" to "2",
            "美漫" to "3",
            "国漫" to "4",
            "韩漫" to "5",
            "未分类" to "6",
        ),
    )

class TagFilter :
    SelectFilter(
        "剧情",
        listOf(
            "全部", "长条", "大女主", "百合", "耽美", "纯爱", "後宫", "韩漫", "奇幻", "轻小说",
            "生活", "悬疑", "格斗", "搞笑", "伪娘", "竞技", "职场", "萌系", "冒险", "治愈",
            "都市", "霸总", "神鬼", "侦探", "爱情", "古风", "欢乐向", "科幻", "穿越", "性转换",
            "校园", "美食", "剧情", "热血", "节操", "励志", "异世界", "历史", "战争", "恐怖",
        ).map { it to it },
    )
