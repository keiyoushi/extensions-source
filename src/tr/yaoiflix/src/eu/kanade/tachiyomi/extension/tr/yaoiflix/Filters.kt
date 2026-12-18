package eu.kanade.tachiyomi.extension.tr.yaoiflix

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

fun getFilters() = FilterList(SortFilter())

class SortFilter :
    Filter.Select<String>(
        "Sırala",
        SORTS.map { it.first }.toTypedArray(),
    ) {
    val value get() = SORTS[state].second
}

private val SORTS = listOf(
    "En popüler" to "populer",
    "En çok görüntülenen" to "goruntulenme",
    "En yüksek puanlı" to "puan",
    "En yeni eklenen" to "yeni",
    "Son güncellenen" to "guncel",
    "En çok takip edilen" to "takip",
    "Alfabetik (A-Z)" to "a-z",
    "Alfabetik (Z-A)" to "z-a",
)
