package eu.kanade.tachiyomi.multisrc.hentaithai

import eu.kanade.tachiyomi.source.model.Filter

class SortFilter : Filter.Select<String>("เรียงตาม", SortOrder.entries.map { it.title }.toTypedArray()) {
    val selected: SortOrder get() = SortOrder.entries[state]
}

enum class SortOrder(val title: String, val rankingPath: String? = null) {
    POPULAR("เรื่องเด่น"),
    LATEST("ล่าสุด"),
    DAY("อันดับวัน", "top-day/"),
    WEEK("อันดับสัปดาห์", "top-week/"),
    MONTH("อันดับเดือน", "top-month/"),
    YEAR("อันดับปี", "top-year/"),
}

class TagFilter(private val tags: List<Pair<String, String>>) : Filter.Select<String>("แท็ก", arrayOf("ทั้งหมด") + tags.map { it.first }) {
    /** Tag id, null for none. */
    val selected: String? get() = if (state == 0) null else tags[state - 1].second
}
