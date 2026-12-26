package eu.kanade.tachiyomi.extension.uk.mangashelter

import eu.kanade.tachiyomi.source.model.Filter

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

internal class GenresFilter(options: List<Pair<String, String>>) : TriStateFilter("Жанри", options)
internal class AuthorFilter(options: List<Pair<String, String>>) : SelectFilter("Автор", options, "")
internal class TranslatorFilter(options: List<Pair<String, String>>) : SelectFilter("Автор перекладу", options, "")
internal class TypeFilter :
    SelectFilter(
        "Тип",
        listOf(
            "Будь-який тип" to "",
            "Манґа" to "manga",
            "Манхва" to "manhwa",
            "Комікси" to "comics",
        ),
        "",
    )
