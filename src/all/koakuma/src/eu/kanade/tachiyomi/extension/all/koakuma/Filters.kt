package eu.kanade.tachiyomi.extension.all.koakuma

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import okhttp3.HttpUrl

class SortFilter(state: Int = 0) :
    Filter.Select<String>(
        "Sort by",
        SORTS.map { it.first }.toTypedArray(),
        state,
    ) {
    val value get() = SORTS[state].second
}

class Option(name: String, val value: String) : Filter.CheckBox(name)

abstract class OptionGroup(
    name: String,
    val param: String,
    options: List<Pair<String, String>>,
) : Filter.Group<Option>(name, options.map { Option(it.first, it.second) }) {
    protected val selected get() = state.filter { it.state }.map { it.value }

    abstract val value: String?
}

class BitmaskFilter(name: String, param: String, options: List<Pair<String, String>>) : OptionGroup(name, param, options) {
    override val value get() = selected.sumOf { it.toInt() }.takeIf { it > 0 }?.toString()
}

class LanguageFilter(checked: Set<String>) : OptionGroup("Language", "lang", LANGUAGES) {
    init {
        state.forEach { it.state = it.value in checked }
    }

    override val value get() = selected.takeIf { it.isNotEmpty() }?.joinToString(",")
}

/** Comma-separated values for one keyword of the site's search; a leading `-` leaves them out. */
class KeywordFilter(name: String, private val keyword: String, private val quoted: Boolean = true) : Filter.Text(name) {
    val terms get() = state.commaList().map { value ->
        val exclude = value.startsWith('-')
        val term = value.removePrefix("-").trim()
        (if (exclude) "-" else "") + "$keyword:" + if (quoted) "\"$term\"" else term
    }
}

class SaveSearchFilter : Filter.Text("Save as entry named")

fun String.commaList() = split(',').map { it.trim() }.filter { it.isNotEmpty() }

fun getFilters(languages: Set<String>) = FilterList(
    SortFilter(),
    BitmaskFilter("Category", "cat", CATEGORIES),
    BitmaskFilter("Partition", "part", PARTITIONS),
    LanguageFilter(languages),
    Filter.Separator(),
    Filter.Header("Separate with commas, - to exclude"),
    KeywordFilter("Tags", "tag"),
    KeywordFilter("Female tags", "female"),
    KeywordFilter("Male tags", "male"),
    KeywordFilter("Mixed tags", "mixed"),
    KeywordFilter("Other tags", "other"),
    KeywordFilter("Artists", "artist"),
    KeywordFilter("Groups", "group"),
    KeywordFilter("Parodies", "parody"),
    KeywordFilter("Characters", "character"),
    KeywordFilter("Magazines", "magazine"),
    KeywordFilter("Cosplayers", "cosplayer"),
    KeywordFilter("Pages (e.g. >20)", "pages", quoted = false),
    KeywordFilter("Rating (e.g. >=4)", "rating", quoted = false),
    KeywordFilter("Uploaded (e.g. <7d)", "uploaded", quoted = false),
    Filter.Separator(),
    Filter.Header("Fill in to save this search as one entry: its galleries become chapters, in the order of the sort (Oldest or Title A–Z suits series)"),
    SaveSearchFilter(),
)

/** The filters a saved search's url holds, under the names they have in the filter list. */
fun HttpUrl.searchFields(): List<Pair<String, Collection<String>>> {
    val sort = if (pathSegments.first() == "popular") "popular:" + queryParameter("window").orEmpty() else queryParameter("sort")
    return listOf(
        "Search" to listOfNotNull(queryParameter("q")),
        "Sort by" to listOfNotNull(SORTS.firstOrNull { it.second == sort }?.first),
        "Category" to CATEGORIES.bitmaskNames(queryParameter("cat")),
        "Partition" to PARTITIONS.bitmaskNames(queryParameter("part")),
        "Language" to LANGUAGES.names(queryParameter("lang")?.commaList().orEmpty()),
    )
}

private fun List<Pair<String, String>>.names(values: Collection<String>) = filter { it.second in values }.map { it.first }

private fun List<Pair<String, String>>.bitmaskNames(value: String?): List<String> {
    val mask = value?.toIntOrNull() ?: return emptyList()
    return filter { it.second.toInt() and mask != 0 }.map { it.first }
}

// "best" is the site's default, which orders by newest without a query
private val SORTS = listOf(
    "Best match" to "best",
    "Newest" to "newest",
    "Oldest" to "oldest",
    "Most favorited" to "favorites",
    "Most viewed" to "views",
    "Top rated" to "rating",
    "Page count" to "pages",
    "Title A–Z" to "title",
    "Title Z–A" to "title-desc",
    "Popular today" to "popular:day",
    // the site's default window, which it redirects away when sent
    "Popular this week" to "popular:",
    "Popular this month" to "popular:month",
    "Popular, 6 months" to "popular:halfyear",
    "Popular this year" to "popular:year",
)

val NEWEST_SORT = SORTS.indexOfFirst { it.second == "newest" }
val POPULAR_SORT = SORTS.indexOfFirst { it.second == "popular:" }

private val CATEGORIES = listOf(
    "Doujinshi" to "2",
    "Manga" to "1",
    "Artist CG" to "4",
    "Non-H" to "8",
    "Cosplay" to "16",
)

private val PARTITIONS = listOf(
    "Koharu" to "1",
    "Sukebe" to "2",
    "Koakuma" to "4",
)

// in the order the site lists them in its urls
val LANGUAGES = listOf(
    "No text" to "zxx",
    "Japanese" to "ja",
    "English" to "en",
    "Chinese" to "zh",
    "French" to "fr",
    "Italian" to "it",
    "Korean" to "ko",
    "Portuguese" to "pt",
)
