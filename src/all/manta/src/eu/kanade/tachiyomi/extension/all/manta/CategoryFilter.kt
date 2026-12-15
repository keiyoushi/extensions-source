package eu.kanade.tachiyomi.extension.all.manta

import eu.kanade.tachiyomi.source.model.Filter

class CategoryFilter(
    name: String,
    private val options: List<Pair<String, String>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val tagId get() = options[state].second

    companion object {
        fun options(lang: String) = if (lang == "es") {
            listOf(
                "Nueva" to "288",
                "Exclusiva" to "289",
                "Finalizada" to "287",
                "Romantasía" to "355",
                "Romance" to "3",
                "BL" to "16",
                "Comedia" to "13",
                "Histórico" to "7",
                "Vida cotidiana" to "11",
            )
        } else {
            listOf(
                "Unlimited" to "359",
                "New" to "288",
                "Exclusive" to "289",
                "Completed" to "287",
                "Event" to "354",
                "Romantasy" to "355",
                "Romance" to "3",
                "Fantasy/Sci-Fi" to "14",
                "Drama" to "2",
                "Thriller" to "231",
                "BL" to "16",
                "GL" to "17",
                "Nonfiction" to "249",
                "Action & Adventure" to "361",
                "Comedy" to "13",
                "Historical" to "7",
                "Horror" to "1",
                "School life" to "74",
                "Slice of life" to "11",
                "Sports" to "6",
                "Suspense & Thriller" to "362",
            )
        }
    }
}
