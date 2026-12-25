package eu.kanade.tachiyomi.extension.ko.goraetoon

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

interface ListFilter {
    fun applyFilter(list: List<SeriesDto>): List<SeriesDto>
}

abstract class SelectFilter(
    name: String,
    private val options: List<Pair<String, String>>,
    state: Int = 0,
) : Filter.Select<String>(name, options.map { it.second }.toTypedArray(), state),
    ListFilter {
    val selected get() = options[state].first
}

class Order(state: Int = LATEST) : SelectFilter("정렬", ORDERS, state) {
    override fun applyFilter(list: List<SeriesDto>): List<SeriesDto> = when (state) {
        POPULAR -> list.sortedByDescending { it.views }
        else -> list.sortedByDescending { it.latestEpisodeId }
    }

    companion object {
        const val LATEST = 0
        const val POPULAR = 1
        private val ORDERS = listOf("latest" to "최신순", "popular" to "인기순")
    }
}

class StatusFilter(statuses: Map<String, String>) : SelectFilter("연재 상태", listOf(ALL) + statuses.toList()) {
    override fun applyFilter(list: List<SeriesDto>): List<SeriesDto> = if (selected.isEmpty()) list else list.filter { it.status == selected }
}

class AgeRatingFilter(ratings: Map<String, String>) : SelectFilter("연령", listOf(ALL) + ratings.toList()) {
    override fun applyFilter(list: List<SeriesDto>): List<SeriesDto> = if (selected.isEmpty()) list else list.filter { it.ageRating == selected }
}

class PlatformFilter(platforms: List<OptionDto>) : SelectFilter("플랫폼", listOf(ALL) + platforms.map { it.slug to it.name }) {
    override fun applyFilter(list: List<SeriesDto>): List<SeriesDto> = if (selected.isEmpty()) list else list.filter { it.platform?.slug == selected }
}

class PublishDayFilter(days: Map<String, String>) : SelectFilter("연재일", listOf(ALL) + days.toList()) {
    override fun applyFilter(list: List<SeriesDto>): List<SeriesDto> = if (selected.isEmpty()) list else list.filter { it.publishDay == selected }
}

class TriFilter(name: String, val slug: String) : Filter.TriState(name)

class GenreFilter(genres: List<OptionDto>) :
    Filter.Group<TriFilter>("장르", genres.map { TriFilter(it.name, it.slug) }),
    ListFilter {
    override fun applyFilter(list: List<SeriesDto>): List<SeriesDto> {
        val included = state.filter { it.isIncluded() }.map { it.slug }
        val excluded = state.filter { it.isExcluded() }.map { it.slug }
        if (included.isEmpty() && excluded.isEmpty()) return list
        return list.filter { series ->
            val slugs = series.genreSlugs
            slugs.containsAll(included) && excluded.none { it in slugs }
        }
    }
}

private val ALL = "" to "전체"

fun getFilters(options: OptionsDto) = FilterList(
    Order(),
    StatusFilter(options.statuses),
    AgeRatingFilter(options.ageRatings),
    PlatformFilter(options.platforms),
    PublishDayFilter(options.days),
    GenreFilter(options.genres),
)
