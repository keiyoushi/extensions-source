package eu.kanade.tachiyomi.extension.tr.dxdfansub

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

abstract class ParameterFilter(name: String, private val parameter: String, private val options: List<Pair<String, String>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {

    fun addTo(url: HttpUrl.Builder) {
        val value = options[state].second
        if (value.isNotEmpty()) url.addQueryParameter(parameter, value)
    }
}

class SortFilter :
    ParameterFilter(
        "Sıralama",
        "sort",
        listOf(
            "En Yeni" to "latest",
            "Popüler" to "popular",
            "Puan" to "rating",
            "A-Z" to "alphabetical",
        ),
    )

class StatusFilter :
    ParameterFilter(
        "Durum",
        "status",
        listOf(
            "Tüm Durumlar" to "",
            "Devam Ediyor" to "ONGOING",
            "Tamamlandı" to "COMPLETED",
            "Ara Verildi" to "HIATUS",
            "Bırakıldı" to "DROPPED",
        ),
    )

class TypeFilter :
    ParameterFilter(
        "Tür",
        "type",
        listOf(
            "Tüm Türler" to "",
            "Manhwa" to "MANHWA",
            "Manhua" to "MANHUA",
            "Manga" to "MANGA",
        ),
    )

// The API only takes one genre, by its name
class GenreFilter(genres: List<String>) : ParameterFilter("Kategori", "genre", listOf("Tümü" to "") + genres.map { it to it })
