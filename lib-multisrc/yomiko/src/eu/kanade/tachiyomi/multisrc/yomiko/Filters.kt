package eu.kanade.tachiyomi.multisrc.yomiko

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

fun getFilters(genres: List<GenreDto>?) = FilterList(listOfNotNull(FormatFilter(), StatusFilter(), genres?.let(::GenreFilter)))

open class OptionFilter(name: String, val parameter: String, private val options: List<Pair<String, String>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selected get() = options[state].second
}

// The site's own "Novel" format is left out: novels are text only
class FormatFilter :
    OptionFilter(
        "Format",
        "format",
        listOf("Tüm Formatlar" to "") + listOf("Manga", "Manhwa", "Manhua", "Webtoon").map { it to it },
    )

class StatusFilter :
    OptionFilter(
        "Durum",
        "status",
        listOf("Tüm Durumlar" to "") +
            listOf("Devam Ediyor", "Tamamlandı", "Yeni Başladı", "Güncel", "Sezon Finali", "Ara Verildi", "Bırakıldı").map { it to it },
    )

class GenreFilter(genres: List<GenreDto>) : OptionFilter("Tür", "genre", genres.map { it.name to it.slug })
