package eu.kanade.tachiyomi.extension.en.mangabolt

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(name: String, private val options: Array<Pair<String, String>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val value get() = options[state].second
}

class SortFilter :
    SelectFilter(
        "Sort by",
        arrayOf(
            "Title A-Z" to "title",
            "Newest added" to "newest",
            "Recently updated" to "updated",
        ),
    )

class StatusFilter :
    SelectFilter(
        "Status",
        arrayOf(
            "All" to "",
            "Publishing" to "publishing",
            "Ongoing" to "Ongoing",
            "Finished" to "finished",
            "On hiatus" to "on hiatus",
            "Discontinued" to "discontinued",
        ),
    )

class TypeFilter :
    SelectFilter(
        "Type",
        arrayOf(
            "All" to "",
            "Manga" to "manga",
            "Manhua" to "manhua",
            "Doujinshi" to "doujinshi",
            "One-shot" to "one-shot",
            "Novel" to "novel",
            "OEL" to "oel",
            "Unknown" to "unknown",
        ),
    )

class Genre(name: String) : Filter.CheckBox(name)

class GenreFilter :
    Filter.Group<Genre>(
        "Genres (matches all selected)",
        listOf(
            "Action", "Adventure", "Cars", "Comedy", "Dementia", "Demons", "Doujinshi", "Drama", "Ecchi",
            "Fantasy", "Game", "Gender Bender", "Harem", "Historical", "Horror", "Isekai", "Josei", "Kids",
            "Magic", "Martial Arts", "Mecha", "Military", "Music", "Mystery", "Parody", "Police",
            "Psychological", "Romance", "Samurai", "School", "Sci-Fi", "Seinen", "Shoujo", "Shoujo Ai",
            "Shounen", "Shounen Ai", "Slice of Life", "Space", "Sports", "Supernatural", "Super Power",
            "Thriller", "Tragedy", "Vampire", "Yaoi", "Yuri",
        ).map(::Genre),
    )
