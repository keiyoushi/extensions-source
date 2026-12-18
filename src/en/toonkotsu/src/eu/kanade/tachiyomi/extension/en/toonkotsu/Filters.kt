package eu.kanade.tachiyomi.extension.en.toonkotsu

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UrlFilter {
    fun addTo(url: HttpUrl.Builder)
}

class SortFilter :
    Filter.Sort("Sort", SORTS.map { it.first }.toTypedArray(), Selection(0, false)),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        val selection = state ?: return
        // Best match, descending, is the site's own default
        if (selection.index == 0 && !selection.ascending) return
        url.setQueryParameter("sort", SORTS[selection.index].second)
        if (selection.ascending) url.addQueryParameter("dir", "asc")
    }

    companion object {
        val SORTS = listOf(
            "Best match" to "relevance",
            "Most read" to "follows",
            "Top rated" to "rating",
            "Latest chapter" to "updated",
            "Recently added" to "added",
            "A-Z" to "title",
            "Newest first" to "year",
        )
    }
}

class CheckBoxOption(name: String, val value: String) : Filter.CheckBox(name)

open class CheckBoxGroup(
    name: String,
    private val param: String,
    options: List<Pair<String, String>>,
) : Filter.Group<CheckBoxOption>(name, options.map { CheckBoxOption(it.first, it.second) }),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        val values = state.filter { it.state }.map { it.value }
        if (values.isNotEmpty()) url.addQueryParameter(param, values.joinToString(","))
    }
}

class StatusFilter :
    CheckBoxGroup(
        "Status",
        "status",
        listOf("Ongoing" to "ongoing", "Completed" to "completed", "Hiatus" to "hiatus", "Cancelled" to "cancelled"),
    )

class DemographicFilter :
    CheckBoxGroup(
        "Demographic",
        "demographic",
        listOf("Shounen" to "shounen", "Shoujo" to "shoujo", "Seinen" to "seinen", "Josei" to "josei", "None" to "none"),
    )

class OriginFilter :
    CheckBoxGroup(
        "Type",
        "origin",
        listOf("Manga" to "ja", "Manhwa" to "ko", "Manhua" to "zh", "Comics" to "en"),
    )

class RatingFilter :
    CheckBoxGroup(
        "Content rating",
        "rating",
        listOf("Safe" to "safe", "Suggestive" to "suggestive", "Erotica" to "erotica", "Pornographic" to "pornographic"),
    )

class TagOption(name: String, val id: String) : Filter.TriState(name)

class TagGroup(name: String, tags: List<FilterTagDto>) : Filter.Group<TagOption>(name, tags.map { TagOption(it.name, it.id) })

class TagModeFilter :
    Filter.Select<String>("Included tags match", arrayOf("All", "Any")),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        if (state == 1) url.addQueryParameter("mode", "any")
    }
}

class NumberFilter(name: String, private val param: String) :
    Filter.Text(name),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        state.trim().toIntOrNull()?.let { url.addQueryParameter(param, it.toString()) }
    }
}

class ChapterCountFilter :
    Filter.Select<String>("Chapters", CHAPTER_COUNTS.map { it.first }.toTypedArray()),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        CHAPTER_COUNTS[state].second?.let { url.addQueryParameter("ch", it) }
    }

    companion object {
        private val CHAPTER_COUNTS = listOf(
            "Any" to null,
            "Up to 30" to "-30",
            "30 to 100" to "30-100",
            "100 to 200" to "100-200",
            "200 or more" to "200-",
        )
    }
}
