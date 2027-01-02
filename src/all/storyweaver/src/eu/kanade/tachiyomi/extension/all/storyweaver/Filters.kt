package eu.kanade.tachiyomi.extension.all.storyweaver

import eu.kanade.tachiyomi.source.model.Filter

class SortFilter :
    Filter.Select<String>(
        "Sort by",
        SORT_OPTIONS.map { it.first }.toTypedArray(),
    ) {
    val selectedValue: String get() = SORT_OPTIONS[state].second
}

class LevelFilter :
    Filter.Group<FilterOption>(
        "Level",
        LEVEL_OPTIONS.map { FilterOption(it.first, it.second) },
    )

class StoryTypeFilter :
    Filter.Group<FilterOption>(
        "Story type",
        STORY_TYPE_OPTIONS.map { FilterOption(it.first, it.second) },
    )

class CategoryFilter(options: List<FilterValueDto>) :
    Filter.Group<FilterOption>(
        "Categories",
        options.map { FilterOption(it.name, it.queryValue) },
    )

class PublisherFilter(options: List<FilterValueDto>) :
    Filter.Group<FilterOption>(
        "Publishers",
        options.map { FilterOption(it.name, it.queryValue) },
    )

class LanguageFilter(options: List<FilterValueDto>) :
    Filter.Group<FilterOption>(
        "Languages",
        options.map { FilterOption(it.name, it.queryValue) },
    )

class FilterOption(name: String, val value: String) : Filter.CheckBox(name)

private val SORT_OPTIONS = listOf(
    "Most Viewed" to "Most Viewed",
    "Most Liked" to "Most Liked",
    "New Arrivals" to "New Arrivals",
    "Editor's Picks" to "Editor's Picks",
    "Ratings" to "Ratings",
)

private val LEVEL_OPTIONS = listOf(
    "Level 1 (Emergent Readers)" to "5",
    "Level 1" to "1",
    "Level 2" to "2",
    "Level 3" to "3",
    "Level 4" to "4",
)

private val STORY_TYPE_OPTIONS = listOf(
    "Read" to "read",
    "Readalong" to "audio",
    "GIF" to "gif",
)
