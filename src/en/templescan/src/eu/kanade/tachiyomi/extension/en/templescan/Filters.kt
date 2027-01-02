package eu.kanade.tachiyomi.extension.en.templescan

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

private val STATUSES = arrayOf("All", "Ongoing", "Completed", "Hiatus", "Canceled", "Dropped")

private val ORDERS = listOf(
    "Latest update" to "update",
    "Recently added" to "added",
    "Most viewed" to "views",
    "Title A–Z" to "title",
)

class StatusFilter : Filter.Select<String>("Status", STATUSES) {
    val selected get() = if (state == 0) null else STATUSES[state]
}

class OrderFilter(default: String) :
    Filter.Select<String>(
        "Order by",
        ORDERS.map { it.first }.toTypedArray(),
        ORDERS.indexOfFirst { it.second == default }.coerceAtLeast(0),
    ) {
    val selected get() = ORDERS[state].second
}

fun getFilters() = FilterList(
    StatusFilter(),
    OrderFilter("views"),
)
