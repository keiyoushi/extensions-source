package eu.kanade.tachiyomi.multisrc.hentaireadio

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

internal fun getFilters() = FilterList(
    StatusFilter(),
    SortFilter(),
    Filter.Separator(),
    GenreFilter(),
)

open class UriPartFilter(displayName: String, private val vals: Array<Pair<String, String>>) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
    fun toUriPart() = vals[state].second
}

class StatusFilter :
    UriPartFilter(
        "Status",
        arrayOf(
            "All" to "all",
            "Completed" to "complete",
            "Ongoing" to "in-process",
            "Hiatus" to "pause",
        ),
    )

class SortFilter :
    UriPartFilter(
        "Sort By",
        arrayOf(
            "Latest update" to "lastest-chap",
            "Top all" to "top-manga",
            "Hot" to "hot",
            "New" to "lastest-manga",
            "Top month" to "top-month",
            "Top week" to "top-week",
            "Top day" to "top-day",
            "Follow" to "follow",
            "Comment" to "comment",
            "Num. Chapter" to "num-chap",
        ),
    )

internal class GenreFilter :
    UriPartFilter(
        "Genre",
        arrayOf(
            "All genres" to "",
            "Adult" to "adult",
            "Action" to "action",
            "Adaptation" to "adaptation",
            "Adventure" to "adventure",
            "Anime" to "anime",
            "Comedy" to "comedy",
            "Completed" to "completed",
            "Cooking" to "cooking",
            "Crime" to "crime",
            "Crossdressing" to "crossdressin",
            "Delinquents" to "delinquents",
            "Demons" to "demons",
            "Detective" to "detective",
            "Drama" to "drama",
            "Ecchi" to "ecchi",
            "Fantasy" to "fantasy",
            "Game" to "game",
            "Ghosts" to "ghosts",
            "Hentai" to "hentai",
            "Harem" to "harem",
            "Historical" to "historical",
            "Horror" to "horror",
            "Isekai" to "isekai",
            "Josei" to "josei",
            "Magic" to "magic",
            "Magical" to "magical",
            "Manhua" to "manhua",
            "Manhwa" to "manhwa",
            "Martial Arts" to "martial-arts",
            "Mature" to "mature",
            "Mecha" to "mecha",
            "Medical" to "medical",
            "Military" to "military",
            "Moder" to "moder",
            "Monsters" to "monsters",
            "Music" to "music",
            "Mystery" to "mystery",
            "Office Workers" to "office-workers",
            "One shot" to "one-shot",
            "Philosophical" to "philosophical",
            "Police" to "police",
            "Reincarnation" to "reincarnation",
            "Reverse" to "reverse",
            "Reverse harem" to "reverse-harem",
            "Romance" to "romance",
            "Royal family" to "royal-family",
            "Smut" to "smut",
            "School Life" to "school-life",
            "Sci-fi" to "scifi",
            "Seinen" to "seinen",
            "Shoujo" to "shoujo",
            "Shoujo Ai" to "shoujo-ai",
            "Shounen" to "shounen",
            "Shounen Ai" to "shounen-ai",
            "Slice of Life" to "slice-of-life",
            "Sports" to "sports",
            "Super power" to "super-power",
            "Superhero" to "superhero",
            "Supernatural" to "supernatural",
            "Survival" to "survival",
            "Thriller" to "thriller",
            "Time Travel" to "time-travel",
            "Tragedy" to "tragedy",
            "Vampire" to "vampire",
            "Villainess" to "villainess",
            "Webtoons" to "webtoons",
            "Yaoi" to "yaoi",
            "Yuri" to "yuri",
            "Zombies" to "zombies",
        ),
    )
