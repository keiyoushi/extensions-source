package eu.kanade.tachiyomi.extension.ru.rutoki

import eu.kanade.tachiyomi.source.model.Filter

class TypeFilter :
    Filter.Select<String>(
        "Тип (без поиска по названию)",
        TYPES.map { it.first }.toTypedArray(),
    ) {
    val value get() = TYPES[state].second
}

class GenreFilter(genres: List<GenreDto>) :
    Filter.Group<Genre>(
        "Жанры (только с поиском по названию)",
        genres.map { Genre(it.name, it.index) },
    ) {
    val included get() = state.filter { it.isIncluded() }.map { it.index }.toSet()
    val excluded get() = state.filter { it.isExcluded() }.map { it.index }.toSet()
}

class Genre(name: String, val index: Int) : Filter.TriState(name)

// The site's default list first
private val TYPES = listOf(
    "Манхва" to "manhwa",
    "Манга" to "manga",
    "Маньхуа" to "manhua",
    "Комиксы" to "comics",
)
