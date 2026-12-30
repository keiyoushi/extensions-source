package eu.kanade.tachiyomi.extension.id.holotoon

import eu.kanade.tachiyomi.source.model.Filter

internal open class SelectFilter(
    name: String,
    val param: String,
    private val options: List<Pair<String, String?>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val value get() = options[state].second
}

internal class SortFilter :
    SelectFilter(
        "Urutkan",
        "sort",
        listOf(
            "Terbaru" to "latest",
            "Populer" to "popular",
            "Rating" to "rating",
            "A-Z" to "az",
        ),
    )

internal class TypeFilter :
    SelectFilter(
        "Tipe",
        "type",
        listOf(
            "Semua" to null,
            "Manga" to "manga",
            "Manhwa" to "manhwa",
            "Manhua" to "manhua",
            "Comic" to "comic",
            "Webtoon" to "webtoon",
        ),
    )

internal class StatusFilter :
    SelectFilter(
        "Status",
        "status",
        listOf(
            "Semua" to null,
            "Ongoing" to "ongoing",
            "Completed" to "completed",
            "Hiatus" to "hiatus",
        ),
    )

internal class GenreFilter(genres: List<Pair<String, String>>) : SelectFilter("Genre", "genre", listOf("Semua" to null) + genres)
