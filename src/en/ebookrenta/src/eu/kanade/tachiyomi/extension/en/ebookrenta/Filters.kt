package eu.kanade.tachiyomi.extension.en.ebookrenta

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter<T>(displayName: String, private val vals: Array<Pair<String, T>>) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
    val value: T
        get() = vals[state].second
}

class SortFilter :
    SelectFilter<String>(
        "Sort by",
        arrayOf(
            "Relevance" to "relevance",
            "Best Sellers" to "sales_month",
            "Newest" to "latest_release_at",
            "Price: Low to High" to "purchase_price",
        ),
    )

class GenreFilter :
    SelectFilter<String?>(
        "Genre",
        arrayOf(
            "All" to null,
            "Classic Romance" to "Classic_Romance_Manga",
            "Explicit" to "Explicit_Manga",
            "Ladies" to "Ladies_Manga",
            "Mature Romance" to "Mature_Romance_Manga",
            "Shojo" to "Shojo_Manga",
            "Shonen" to "Shonen_Manga",
            "Yaoi" to "Yaoi_Manga",
            "Yuri" to "Yuri_Manga",
        ),
    )

class CompletedFilter : Filter.CheckBox("Completed only")
