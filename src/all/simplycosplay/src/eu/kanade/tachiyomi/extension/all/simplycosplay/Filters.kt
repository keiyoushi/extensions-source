package eu.kanade.tachiyomi.extension.all.simplycosplay

import eu.kanade.tachiyomi.source.model.Filter

class SortFilter : Filter.Select<String>("Sort", arrayOf("Latest", "Hot", "Most viewed", "Top")) {
    val selected get() = arrayOf("", "hot", "most_viewed", "top")[state]
}

class OriginFilter : Filter.Select<String>("Show", arrayOf("All", "Personas", "Archive")) {
    val selected get() = arrayOf("", "persona", "legacy")[state]
}
