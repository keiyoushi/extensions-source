package eu.kanade.tachiyomi.extension.fr.nebulascans

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter<T>(name: String, private val options: List<Pair<String, T>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val value get() = options[state].second
}

class SortFilter :
    SelectFilter<String>(
        "Trier par",
        listOf(
            "Mis à jour" to "recent",
            "Populaires" to "popular",
            "Mieux notés" to "rating",
            "Nouveautés" to "newest",
            "Parution" to "year",
            "A à Z" to "title",
        ),
    )

class TypeFilter :
    SelectFilter<String?>(
        "Type",
        listOf(
            "Tous" to null,
            "Manhwa" to "manhwa",
            "Manga" to "manga",
            "Manhua" to "manhua",
            "Webtoon" to "webtoon",
        ),
    )

class StatusFilter :
    SelectFilter<String?>(
        "Statut",
        listOf(
            "Tous" to null,
            "En cours" to "en_cours",
            "Terminé" to "termine",
            "En pause" to "pause",
            "Abandonné" to "abandonne",
        ),
    )

class RatingFilter :
    SelectFilter<Double?>(
        "Note minimale",
        listOf(
            "Toutes" to null,
            "4,5+" to 4.5,
            "4+" to 4.0,
            "3,5+" to 3.5,
            "3+" to 3.0,
        ),
    )

open class NumberFilter(name: String) : Filter.Text(name) {
    val value get() = state.trim().toIntOrNull()?.takeIf { it > 0 }
}

class MinChaptersFilter : NumberFilter("Chapitres minimum")

class MinYearFilter : NumberFilter("Parution à partir de (année)")

class MaxYearFilter : NumberFilter("Parution jusqu'à (année)")

class GenreTriState(name: String, val id: String) : Filter.TriState(name)

class GenreFilter(genres: List<GenreDto>) : Filter.Group<GenreTriState>("Genres", genres.map { GenreTriState(it.nom, it.id) })
