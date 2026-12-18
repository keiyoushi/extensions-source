package eu.kanade.tachiyomi.extension.ar.mangacloud

import eu.kanade.tachiyomi.source.model.Filter

internal open class SelectFilter(name: String, private val options: List<Pair<String, String?>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selected get() = options[state].second
}

internal class SortFilter :
    SelectFilter(
        "ترتيب حسب",
        listOf(
            "الأشهر" to null,
            "آخر التحديثات" to "updatedAt desc",
            "إضافات جديدة" to "createdAt desc",
        ),
    )

internal class StatusFilter :
    SelectFilter(
        "الحالة",
        listOf(
            "الكل" to null,
            "مستمر" to "مستمر",
            "مكتمل" to "مكتمل",
        ),
    )

internal class GenreFilter(genres: List<String>) : SelectFilter("التصنيف", listOf("الكل" to null) + genres.map { it to it })
