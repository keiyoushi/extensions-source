package eu.kanade.tachiyomi.extension.uk.hentaiukr

import eu.kanade.tachiyomi.source.model.Filter

class TriStateFilter(name: String, val value: String) : Filter.TriState(name)

abstract class TriStateGroup(
    name: String,
    options: List<Pair<String, String>>,
) : Filter.Group<TriStateFilter>(
    name,
    options.map { TriStateFilter(it.first, it.second) },
) {
    val included get() = state.filter { it.isIncluded() }.map { it.value }.takeIf { it.isNotEmpty() }
    val excluded get() = state.filter { it.isExcluded() }.map { it.value }.takeIf { it.isNotEmpty() }
}

internal class TagsFilter(options: List<Pair<String, String>>) : TriStateGroup("Теґи", options)
internal class FirstChapterFilter : Filter.CheckBox("Тільки перші розділи (можуть бути помилки)")
internal class TypeFilter :
    TriStateGroup(
        name = "Категорії",
        options = listOf(
            "Манґа" to "manga",
            "Мальопис" to "maliopys",
            "Веб" to "korean",
        ),
    )
