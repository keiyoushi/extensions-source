package eu.kanade.tachiyomi.extension.ja.yawarakaspirits

import eu.kanade.tachiyomi.source.model.Filter

class ListFilter : Filter.Select<String>("作品", LISTS.map { it.first }.toTypedArray()) {
    val paths get() = LISTS[state].second

    companion object {
        const val ONGOING = "series/"
        const val ONE_SHOTS = "shortstory/"

        private val LISTS = listOf(
            "すべて" to listOf(ONGOING, "completion/", ONE_SHOTS),
            "連載中の作品" to listOf(ONGOING),
            "過去の作品" to listOf("completion/"),
            "1話読み切り漫画" to listOf(ONE_SHOTS),
        )
    }
}
