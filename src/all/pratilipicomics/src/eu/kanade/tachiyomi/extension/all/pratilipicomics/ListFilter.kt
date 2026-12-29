package eu.kanade.tachiyomi.extension.all.pratilipicomics

import eu.kanade.tachiyomi.source.model.Filter

class ListFilter(hasLatest: Boolean) :
    Filter.Select<String>(
        "List",
        buildList {
            add("For You")
            add("Top Premium")
            if (hasLatest) add("Recently Updated")
        }.toTypedArray(),
    ) {
    private val listNames = buildList {
        add("comic-for-you")
        add("comic-top-premium")
        if (hasLatest) add("comic-recently-updated")
    }

    fun toListName(): String = listNames.getOrElse(state) { "comic-for-you" }
}
