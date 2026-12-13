package eu.kanade.tachiyomi.extension.fr.mangasoriginesfr

import eu.kanade.tachiyomi.source.model.Filter

class TypeCheckBox(name: String, val type: String) : Filter.CheckBox(name)

class TypeFilter : Filter.Group<TypeCheckBox>("Type", TYPES.map { TypeCheckBox(it.first, it.second) }) {
    val checked get() = state.filter { it.state }.map { it.type }
}

class GenreTriState(name: String, val slug: String) : Filter.TriState(name)

class GenreFilter : Filter.Group<GenreTriState>("Genres", GENRES.map { GenreTriState(it.first, it.second) }) {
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

private val GENRES = listOf(
    "Action" to "action",
    "Adventure" to "adventure",
    "Amitié" to "amitie",
    "Amour" to "amour",
    "Art Martiaux" to "art-martiaux",
    "Aventure" to "aventure",
    "BL" to "bl",
    "Combat" to "combat",
    "Comedy" to "comedy",
    "Comédie" to "comedie",
    "Dark Fantasy" to "dark-fantasy",
    "Drama" to "drama",
    "Drame" to "drame",
    "Dystopie" to "dystopie",
    "Démon" to "demon",
    "Ecchi" to "ecchi",
    "Erotique" to "erotique",
    "Fantastique" to "fantastique",
    "Fantasy" to "fantasy",
    "Guerre" to "guerre",
    "Harem" to "harem",
    "Historique" to "historique",
    "Horreur" to "horreur",
    "Isekai" to "isekai",
    "Jeu" to "jeu",
    "Josei" to "josei",
    "Magie" to "magie",
    "Malédiction" to "malediction",
    "Mature" to "mature",
    "Moderne" to "moderne",
    "Mort" to "mort",
    "Murim" to "murim",
    "Musique" to "musique",
    "Mystère" to "mystere",
    "Post-Apo" to "post-apo",
    "Prison" to "prison",
    "Psychologique" to "psychologique",
    "Religion" to "religion",
    "Returner" to "returner",
    "Romance" to "romance",
    "Réincarnation" to "reincarnation",
    "Régression" to "regression",
    "School life" to "school-life",
    "Sci-fi" to "sci-fi",
    "Seinen" to "seinen",
    "Shojo" to "shojo",
    "Shonen" to "shonen",
    "Slice of Life" to "slice-of-life",
    "Société" to "societe",
    "Sorcellerie" to "sorcellerie",
    "Sport" to "sport",
    "Steampunk" to "steampunk",
    "Supernaturel" to "supernaturel",
    "Surnaturel" to "surnaturel",
    "Tragédie" to "tragedie",
    "Vengeance" to "vengeance",
    "Webcomic" to "webcomic",
    "Yuri" to "yuri",
    "École" to "ecole",
)
