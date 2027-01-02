package eu.kanade.tachiyomi.extension.pt.yuriverso

import eu.kanade.tachiyomi.source.model.Filter

internal class TypeFilter :
    Filter.Select<String>(
        "Tipo",
        OPTIONS.map { it.first }.toTypedArray(),
    ) {
    fun value() = OPTIONS.getOrNull(state)?.second.orEmpty()

    companion object {
        private val OPTIONS = listOf(
            "Todos" to "",
            "Mangá" to "manga",
            "Manhwa" to "manhwa",
            "Manhua" to "manhua",
            "HQ" to "hq",
            "Comic" to "comic",
            "Doujinshi" to "doujin",
        )
    }
}
