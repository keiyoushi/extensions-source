package eu.kanade.tachiyomi.extension.ru.webfandom

import eu.kanade.tachiyomi.source.model.Filter

abstract class OrderByFilter(
    displayName: String,
    val options: List<Pair<String, String>>,
    state: Selection,
) : Filter.Sort(
    displayName,
    options.map { it.first }.toTypedArray(),
    state,
) {
    val selected get() = options[state!!.index].second
    val order get() = if (state!!.ascending) "" else "-"
}

class MultiValueOption(name: String, val value: String) : Filter.CheckBox(name)

abstract class MultiValueFilter(
    name: String,
    options: List<Pair<String, String>>,
) : Filter.Group<MultiValueOption>(
    name = name,
    state = options.map { MultiValueOption(it.first, it.second) },
) {
    val selected get() = state.filter { it.state }.map { it.value }.takeIf { it.isNotEmpty() }
}

internal class OrderBy :
    OrderByFilter(
        "Сортировка",
        listOf(
            "По популярности" to "views",
            "По дате" to "date_publication",
            "По количеству глав" to "chapters_count",
        ),
        Selection(0, false),
    )

internal class GenreFilter(data: List<Pair<String, String>>) : MultiValueFilter("Жанры", data)
internal class TagsFilter(data: List<Pair<String, String>>) : MultiValueFilter("Тэги", data)
internal class CategoriesFilter(data: List<Pair<String, String>>) : MultiValueFilter("Категории", data)
internal class StatusFilter : MultiValueFilter("Категории", data) {
    companion object {
        val data = listOf(
            "Закончен" to "FINISHED",
            "Продолжается" to "CONTINUES",
            "Заморожен" to "FROZEN",
            "Нет переводчика" to "NOT_TRANSLATOR",
            "Анонс" to "ANNOUNCE",
            "Лицензировано" to "LICENSED",
        )
    }
}
