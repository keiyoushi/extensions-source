package eu.kanade.tachiyomi.extension.ja.pixivcomic

import eu.kanade.tachiyomi.source.model.Filter

class TagsFilter : Filter.Text("タグ検索")

class CategoryFilter(categories: List<String>) : Filter.Select<String>("カテゴリー", categories.toTypedArray()) {
    val selected get() = values[state]
}
