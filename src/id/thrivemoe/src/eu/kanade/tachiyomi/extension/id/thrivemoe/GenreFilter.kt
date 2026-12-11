package eu.kanade.tachiyomi.extension.id.thrivemoe

import eu.kanade.tachiyomi.source.model.Filter

class GenreFilter :
    Filter.Select<String>(
        "Genre",
        GENRES.map { it.first }.toTypedArray(),
    ) {
    val slug get() = GENRES[state].second

    companion object {
        // Hardcoded in the site's menu too
        private val GENRES = listOf(
            "Semua" to null,
            "Action" to "action",
            "Adventure" to "adventure",
            "Boys' Love" to "boys-love",
            "Comedy" to "comedy",
            "Crime" to "crime",
            "Drama" to "drama",
            "Fantasy" to "fantasy",
            "Girls' Love" to "girls-love",
            "Historical" to "historical",
            "Horror" to "horror",
            "Isekai" to "isekai",
            "Mecha" to "mecha",
            "Medical" to "medical",
            "Mystery" to "mystery",
            "Psychological" to "psychological",
            "Romance" to "romance",
            "Sci-Fi" to "sci-fi",
            "Slice of Life" to "slice-of-life",
            "Sports" to "sports",
            "Superhero" to "superhero",
            "Thriller" to "thriller",
            "Tragedy" to "tragedy",
        )
    }
}
