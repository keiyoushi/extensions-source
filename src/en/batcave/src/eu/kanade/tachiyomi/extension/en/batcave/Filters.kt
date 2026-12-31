package eu.kanade.tachiyomi.extension.en.batcave

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull

class TriStateItem(val item: FilterItem) : Filter.TriState(item.name)

open class TriStateGroup(name: String, items: List<FilterItem>) : Filter.Group<TriStateItem>(name, items.map(::TriStateItem)) {
    val included get() = state.filter { it.isIncluded() }.map { it.item.id }
    val excluded get() = state.filter { it.isExcluded() }.map { it.item.id }
}

class PublisherFilter(publishers: List<FilterItem>) :
    Filter.Group<TriStateGroup>(
        "Popular publishers",
        publishers
            .groupBy { it.name.first().uppercaseChar().takeIf { letter -> letter in 'A'..'Z' }?.toString() ?: "0-9" }
            .toSortedMap()
            .map { (letter, items) -> TriStateGroup(letter, items.sortedBy { it.name }) },
    ) {
    val included get() = state.flatMap { it.included }
    val excluded get() = state.flatMap { it.excluded }
}

class GenreFilter(genres: List<FilterItem>) : TriStateGroup("Genre", genres)

class AgeRatingFilter(ageRatings: List<FilterItem>) : TriStateGroup("Age rating", ageRatings)

class StatusFilter : Filter.Select<String>("Status", arrayOf("Any", "Ongoing", "Completed")) {
    val selected get() = if (state == 0) emptyList() else listOf(values[state])
}

class YearText(name: String) : Filter.Text(name) {
    val year get() = if (state.isEmpty()) null else state.toIntOrNull() ?: throw Exception("Year must be a number")
}

class YearFilter : Filter.Group<YearText>("Year of issue", listOf(YearText("From"), YearText("To"))) {
    val from get() = state[0].year
    val to get() = state[1].year
}

class WriterFilter : Filter.Text("Writer")

class ArtistFilter : Filter.Text("Artist")

class PublisherText : Filter.Text("Publisher")

class SortFilter(state: Int = 0) : Filter.Select<String>("Sort", SORTS.map { it.first }.toTypedArray(), state) {
    val selected get() = SORTS[state].second

    companion object {
        const val UPDATED = 2
    }
}

private val SORTS = listOf(
    "Popular" to "popular",
    "Top rated" to "rating",
    "Updated" to "edited",
    "Newest" to "latest",
    "Title" to "title",
)

fun FilterList.toCatalogRequest(page: Int, limit: Int): CatalogRequest {
    val genres = firstInstanceOrNull<GenreFilter>()
    val publishers = firstInstanceOrNull<PublisherFilter>()
    val ageRatings = firstInstanceOrNull<AgeRatingFilter>()
    val years = firstInstanceOrNull<YearFilter>()
    return CatalogRequest(
        page = page,
        limit = limit,
        sort = firstInstance<SortFilter>().selected,
        genres = genres?.included.orEmpty(),
        excludedGenres = genres?.excluded.orEmpty(),
        publishers = publishers?.included.orEmpty(),
        excludedPublishers = publishers?.excluded.orEmpty(),
        ageRatings = ageRatings?.included.orEmpty(),
        excludedAgeRatings = ageRatings?.excluded.orEmpty(),
        statuses = firstInstanceOrNull<StatusFilter>()?.selected.orEmpty(),
        yearFrom = years?.from,
        yearTo = years?.to,
        writer = firstInstanceOrNull<WriterFilter>()?.state?.ifEmpty { null },
        artist = firstInstanceOrNull<ArtistFilter>()?.state?.ifEmpty { null },
        publisher = firstInstanceOrNull<PublisherText>()?.state?.ifEmpty { null },
    )
}
