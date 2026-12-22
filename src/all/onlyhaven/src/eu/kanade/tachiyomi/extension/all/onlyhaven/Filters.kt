package eu.kanade.tachiyomi.extension.all.onlyhaven

import eu.kanade.tachiyomi.source.model.Filter

val SERVICE_VALUES = arrayOf("onlyfans", "fansly", "patreon")

private val SERVICE_LABELS = arrayOf("All services", "OnlyFans", "Fansly", "Patreon")

private val GENDER_VALUES = arrayOf("woman", "man", "trans_woman", "trans_man", "nonbinary", "group", "uncategorized")

private val GENDER_LABELS = arrayOf("All genders", "Woman", "Man", "Trans woman", "Trans man", "Nonbinary", "Group", "Uncategorized")

private val SORT_VALUES = arrayOf("bookmarked", "indexed", "updated", "name", "service", "dm_count", "post_count")

private val SORT_LABELS = arrayOf("Bookmarked", "Recently indexed", "Recently updated", "Name", "Service", "DM count", "Post count")

private val CONTENT_VALUES = arrayOf("imported", "empty")

private val CONTENT_LABELS = arrayOf("All creators", "With imported content", "Without content")

fun serviceLabel(service: String): String = when (service) {
    "onlyfans" -> "OnlyFans"
    "fansly" -> "Fansly"
    "patreon" -> "Patreon"
    else -> service
}

class ServiceFilter : Filter.Select<String>("Service", SERVICE_LABELS) {
    val value: String? get() = SERVICE_VALUES.getOrNull(state - 1)
}

class GenderFilter : Filter.Select<String>("Gender", GENDER_LABELS) {
    val value: String? get() = GENDER_VALUES.getOrNull(state - 1)
}

class SortFilter : Filter.Select<String>("Sort", SORT_LABELS) {
    val value: String get() = SORT_VALUES[state]
}

class ContentFilter : Filter.Select<String>("Content", CONTENT_LABELS) {
    val value: String? get() = CONTENT_VALUES.getOrNull(state - 1)
}

class TagFilter : Filter.Text("Tag slugs (comma separated)")
