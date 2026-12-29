package eu.kanade.tachiyomi.extension.uk.uamanga

import eu.kanade.tachiyomi.source.model.Filter

abstract class SelectFilter(
    name: String,
    private val options: List<Pair<String, String>>,
    defaultValue: String? = null,
) : Filter.Select<String>(
    name = name,
    values = options.map { it.first }.toTypedArray(),
    state = options.indexOfFirst { it.second == defaultValue }.takeIf { it >= 0 } ?: 0,
) {
    val selected get() = options[state].second.takeIf { it.isNotBlank() }
}

class TriStateOption(name: String, val value: String) : Filter.TriState(name)

abstract class TriStateFilter(
    name: String,
    options: List<Pair<String, String>>,
) : Filter.Group<TriStateOption>(
    name,
    options.map { TriStateOption(it.first, it.second) },
) {
    val included get() = state.filter { it.isIncluded() }.map { it.value }.takeIf { it.isNotEmpty() }
    val excluded get() = state.filter { it.isExcluded() }.map { it.value }.takeIf { it.isNotEmpty() }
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

internal class SortFilter :
    SelectFilter(
        name = "Сортувати",
        options = listOf(
            "За назвою" to "title",
            "За переглядами" to "popular",
            "Популярне зараз" to "trending",
            "Нещодавно додані" to "newest",
            "За рейтингом" to "rating",
            "Нещодавно оновлені" to "updated",
        ),
        defaultValue = "popular",
    )

internal class GenresFilter(data: List<Pair<String, String>>) : TriStateFilter("Жанри", data)
internal class TagsFilter(data: List<Pair<String, String>>) : TriStateFilter("Теги", data)
internal class TypeFilter :
    TriStateFilter(
        name = "Тип",
        options = listOf(
            "Манґа" to "manga",
            "Манхва" to "manhwa",
            "Маньхва" to "manhua",
            "OEL" to "oel",
        ),
    )
internal class StatusFilter :
    TriStateFilter(
        name = "Статус",
        options = listOf(
            "Онґоїнґ" to "ongoing",
            "Завершено" to "completed",
            "Перерва" to "hiatus",
            "Скасовано" to "cancelled",
        ),
    )
internal class ContentRatingFilter :
    MultiValueFilter(
        name = "Рейтинг вмісту",
        options = listOf(
            "Загальне" to "safe",
            "Спокусливе" to "suggestive",
            "Еротичне" to "erotica",
            "Доросле" to "pornographic",
        ),
    )
