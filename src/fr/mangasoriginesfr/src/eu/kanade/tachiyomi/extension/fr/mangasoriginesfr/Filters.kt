package eu.kanade.tachiyomi.extension.fr.mangasoriginesfr

import eu.kanade.tachiyomi.source.model.Filter

class TypeCheckBox(name: String, val type: String) : Filter.CheckBox(name)

class TypeFilter : Filter.Group<TypeCheckBox>("Type", TYPES.map { TypeCheckBox(it.first, it.second) }) {
    val checked get() = state.filter { it.state }.map { it.type }
}

class GenreTriState(name: String, val slug: String) : Filter.TriState(name)

class GenreFilter(genres: List<GenreDto>) : Filter.Group<GenreTriState>("Genres", genres.map { GenreTriState(it.name, it.slug) }) {
    val included get() = state.filter { it.isIncluded() }.map { it.slug }
    val excluded get() = state.filter { it.isExcluded() }.map { it.slug }
}

sealed class SelectFilter<T>(name: String, private val options: List<Pair<String, T>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selected get() = options[state].second
}

class StatusFilter : SelectFilter<Boolean?>("Statut", listOf("Tous" to null, "En cours" to false, "Terminés" to true))

class ChapterCountFilter : SelectFilter<IntRange?>("Chapitres", listOf("Tous" to null, "- de 50" to 0..49, "50 à 150" to 50..150, "+ de 150" to 151..Int.MAX_VALUE))

class RatingFilter : SelectFilter<Double>("Note", listOf("Toutes" to 0.0, "3 et +" to 3.0, "4 et +" to 4.0, "4,5 et +" to 4.5))

class SortFilter : SelectFilter<String>("Trier par", listOf("Récents" to "recents", "Populaires" to "populaire", "Mieux notés" to "notes", "De A à Z" to "az"))

private val TYPES = listOf(
    "Manhwa" to "manhwa",
    "Manhua" to "manhua",
    "Manga" to "manga",
)
