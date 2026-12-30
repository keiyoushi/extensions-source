package eu.kanade.tachiyomi.extension.en.neonichiban

import eu.kanade.tachiyomi.source.model.Filter

enum class Show(val label: String) {
    ALL("All series"),
    ISSUES("Issues and creators"),
    FREE("Free issues"),
    COLLECTION("My collection"),
}

class ShowFilter : Filter.Select<String>("Show", Show.entries.map { it.label }.toTypedArray()) {
    val selected get() = Show.entries[state]
}

class SortFilter : Filter.Sort("Sort (all series)", SORTS.map { it.first }.toTypedArray(), Selection(0, false)) {
    val orderBy get() = SORTS[state!!.index].second
    val direction get() = if (state!!.ascending) "ASC" else "DESC"
}

private val SORTS = listOf(
    "Last updated" to "updated_at",
    "Date added" to "created_at",
    "Start date" to "start_date",
    "Title" to "title",
)

class PublisherFilter(private val publishers: List<PublisherDto>) : Filter.Select<String>("Publisher (all series)", arrayOf("All") + publishers.map { it.name }) {
    val selected get() = publishers.getOrNull(state - 1)?.slug
}
