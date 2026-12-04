package eu.kanade.tachiyomi.extension.ja.momonga

import eu.kanade.tachiyomi.source.model.Filter

class CategoryFilter :
    Filter.Select<String>(
        "カテゴリーグループ",
        CATEGORIES.map { it.first }.toTypedArray(),
    ) {
    fun toUriPart() = CATEGORIES[state].second
}

private val CATEGORIES = arrayOf(
    "人気" to "popularity",
    "同人誌" to "fanzine",
    "商業誌" to "magazine",
    "急上昇" to "trend",
    "高評価" to "rated",
)
