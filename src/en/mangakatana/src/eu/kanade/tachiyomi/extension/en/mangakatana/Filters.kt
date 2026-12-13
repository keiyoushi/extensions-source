package eu.kanade.tachiyomi.extension.en.mangakatana

import eu.kanade.tachiyomi.source.model.Filter

class TypeFilter :
    UriPartFilter(
        "Text search by",
        arrayOf(
            "Title" to "book_name",
            "Author" to "author",
        ),
    )

class Genre(val id: String, name: String) : Filter.TriState(name)
class GenreList : Filter.Group<Genre>("Genres", genres.map { (id, name) -> Genre(id, name) })

class GenreInclusionMode :
    UriPartFilter(
        "Genre inclusion mode",
        arrayOf(
            "And" to "and",
            "Or" to "or",
        ),
    )

class ChaptersFilter : Filter.Text("Minimum Chapters")

class SortFilter :
    UriPartFilter(
        "Sort by",
        arrayOf(
            "Latest update" to "latest",
            "New manga" to "new",
            "A-Z" to "az",
            "Number of chapters" to "numc",
        ),
    )

class StatusFilter :
    UriPartFilter(
        "Status",
        arrayOf(
            "All" to null,
            "Cancelled" to "0",
            "Ongoing" to "1",
            "Completed" to "2",
        ),
    )

open class UriPartFilter(displayName: String, val vals: Array<Pair<String, String?>>) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
    fun toUriPart() = vals[state].second
}

private val genres = listOf(
    "4-koma" to "4 koma",
    "action" to "Action",
    "adult" to "Adult",
    "adventure" to "Adventure",
    "artbook" to "Artbook",
    "award-winning" to "Award winning",
    "comedy" to "Comedy",
    "cooking" to "Cooking",
    "doujinshi" to "Doujinshi",
    "drama" to "Drama",
    "ecchi" to "Ecchi",
    "erotica" to "Erotica",
    "fantasy" to "Fantasy",
    "gender-bender" to "Gender Bender",
    "gore" to "Gore",
    "harem" to "Harem",
    "historical" to "Historical",
    "horror" to "Horror",
    "isekai" to "Isekai",
    "josei" to "Josei",
    "loli" to "Loli",
    "manhua" to "Manhua",
    "manhwa" to "Manhwa",
    "martial-arts" to "Martial Arts",
    "mecha" to "Mecha",
    "medical" to "Medical",
    "music" to "Music",
    "mystery" to "Mystery",
    "one-shot" to "One shot",
    "overpowered-mc" to "Overpowered MC",
    "psychological" to "Psychological",
    "reincarnation" to "Reincarnation",
    "romance" to "Romance",
    "school-life" to "School Life",
    "sci-fi" to "Sci-fi",
    "seinen" to "Seinen",
    "sexual-violence" to "Sexual violence",
    "shota" to "Shota",
    "shoujo" to "Shoujo",
    "shoujo-ai" to "Shoujo Ai",
    "shounen" to "Shounen",
    "shounen-ai" to "Shounen Ai",
    "slice-of-life" to "Slice of Life",
    "sports" to "Sports",
    "super-power" to "Super power",
    "supernatural" to "Supernatural",
    "survival" to "Survival",
    "time-travel" to "Time Travel",
    "tragedy" to "Tragedy",
    "webtoon" to "Webtoon",
    "yaoi" to "Yaoi",
    "yuri" to "Yuri",
)
