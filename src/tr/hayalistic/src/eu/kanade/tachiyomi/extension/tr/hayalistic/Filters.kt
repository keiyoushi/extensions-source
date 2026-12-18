package eu.kanade.tachiyomi.extension.tr.hayalistic

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(name: String, private val options: List<Pair<String, String?>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val value get() = options[state].second
}

class SortFilter :
    SelectFilter(
        "Sıralama",
        listOf(
            "Popüler" to "popular",
            "Son Güncellenen" to "updated",
            "Yeni Eklenen" to "new",
            "A-Z" to "az",
        ),
    )

class GenreFilter(options: List<OptionDto>) : SelectFilter("Tür", options.map { it.name to it.value.ifEmpty { null } })

class CompletedFilter : Filter.CheckBox("Tamamlanan")
