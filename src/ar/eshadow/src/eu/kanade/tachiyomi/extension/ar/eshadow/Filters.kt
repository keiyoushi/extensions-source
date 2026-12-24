package eu.kanade.tachiyomi.extension.ar.eshadow

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(name: String, private val options: List<Pair<String, String>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val value get() = options[state].second
}

class StatusFilter :
    SelectFilter(
        "الحالة",
        listOf(
            "أي حالة" to "",
            "مستمر" to "ongoing",
            "مكتمل" to "completed",
            "متوقف" to "hiatus",
        ),
    )

class OrderFilter :
    SelectFilter(
        "الترتيب",
        listOf(
            "الأحدث" to "updated",
            "الأكثر قراءة" to "popular",
            "التقييم" to "rating",
            "العنوان" to "title",
        ),
    )
