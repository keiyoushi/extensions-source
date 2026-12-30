package eu.kanade.tachiyomi.extension.es.mangatv

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia.SelectFilter
import eu.kanade.tachiyomi.source.model.Filter

class DemographyFilter :
    SelectFilter(
        "Demografía",
        arrayOf(
            "Todos" to "all",
            "Josei" to "Josei",
            "Kodomo" to "Kodomo",
            "Seinen" to "Seinen",
            "Shoujo" to "Shoujo",
            "Shounen" to "Shounen",
        ),
    )

class Option(name: String) : Filter.CheckBox(name)

class CheckBoxFilter(name: String, val parameter: String, options: List<String>) : Filter.Group<Option>(name, options.map(::Option))

val types = listOf("Comic", "Doujinshi", "Manga", "Manhua", "Manhwa", "Novela", "Oel", "One Shot", "One-Shot", "Webtoon")
