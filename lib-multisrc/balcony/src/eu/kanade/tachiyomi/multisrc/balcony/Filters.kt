package eu.kanade.tachiyomi.multisrc.balcony

import eu.kanade.tachiyomi.source.model.Filter
import keiyoushi.lib.i18n.Intl
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

class SortFilter(title: String, names: Array<String>) : Filter.Select<String>(title, names) {
    val value get() = SORTS[state]

    companion object {
        private val SORTS = arrayOf("POPULAR", "LATEST", "LATEST_BOM")
    }
}

class TypeFilter(title: String, names: Array<String>) : Filter.Select<String>(title, names) {
    val value get() = TYPES[state]

    companion object {
        const val WEBTOON = "COMIC"
        private val TYPES = arrayOf(WEBTOON, "CARTOON")
    }
}

class FreeFilter(title: String) : Filter.CheckBox(title)

class ScheduleFilter(intl: Intl) :
    Filter.Select<String>(
        intl["schedule"],
        arrayOf(intl["schedule_all"], *getDayNames(intl.chosenLanguage), intl["schedule_ten"], intl["schedule_complete"]),
    ) {
    val value get() = VALUES[state]

    companion object {
        private val VALUES = listOf(null) + DayOfWeek.entries.map { it.name } + "TEN" + "COMPLETE"

        private fun getDayNames(language: String): Array<String> {
            val locale = Locale.forLanguageTag(language)
            return DayOfWeek.entries
                .map { day -> day.getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) } }
                .toTypedArray()
        }
    }
}

class GenreCheckBox(name: String, val internalName: String) : Filter.CheckBox(name)

class GenreFilter(title: String, genres: List<GenreCheckBox>) : Filter.Group<GenreCheckBox>(title, genres) {
    val selected get() = state.filter { it.state }.map { it.internalName }
}
