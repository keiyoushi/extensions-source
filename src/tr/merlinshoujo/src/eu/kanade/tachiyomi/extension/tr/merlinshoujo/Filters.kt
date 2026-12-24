package eu.kanade.tachiyomi.extension.tr.merlinshoujo

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface ParameterFilter {
    fun addTo(url: HttpUrl.Builder)
}

abstract class SelectFilter(name: String, private val parameter: String, private val options: List<Pair<String, String>>) :
    Filter.Select<String>(name, options.map { it.first }.toTypedArray()),
    ParameterFilter {

    override fun addTo(url: HttpUrl.Builder) {
        val value = options[state].second
        if (value.isNotEmpty()) url.setQueryParameter(parameter, value)
    }
}

class SortFilter :
    SelectFilter(
        "Sıralama",
        "nk_sort",
        listOf(
            "Son Güncellenen" to "updated",
            "Yeni Eklenen" to "newest",
            "İlk Eklenen" to "oldest",
            "Ad: A-Z" to "az",
            "Ad: Z-A" to "za",
            "En Yüksek Puan" to "score",
            "En Çok Okunan" to "popular",
        ),
    )

class PortalFilter :
    SelectFilter(
        "Portal",
        "nk_portal",
        listOf(
            "Tümü" to "all",
            "Shounen" to "495",
            "Shoujo" to "496",
        ),
    )

class StatusFilter :
    SelectFilter(
        "Durum",
        "nk_status",
        listOf(
            "Tümü" to "",
            "Devam ediyor" to "Ongoing",
            "Ara verildi" to "Hiatus",
            "Bırakıldı" to "Dropped",
            "Askıya alındı" to "Suspended",
            "Yazar arası" to "Author Hiatus",
            "Yakında başlayacak" to "Coming Soon",
            "Sezon finali" to "Season End",
            "Final" to "Completed",
        ),
    )

class FormatFilter :
    SelectFilter(
        "Format",
        "nk_format",
        listOf(
            "Tümü" to "",
            "Manga" to "Manga",
            "Manhwa" to "Manhwa",
            "Manhua" to "Manhua",
            "Comic" to "Comic",
        ),
    )

class Genre(name: String, val id: String) : Filter.CheckBox(name)

class GenreFilter(genres: Map<String, String>) :
    Filter.Group<Genre>("Türler", genres.map { (name, id) -> Genre(name, id) }),
    ParameterFilter {

    override fun addTo(url: HttpUrl.Builder) {
        // Without an index, the site redirects every page after the first
        state.filter { it.state }.forEachIndexed { index, genre -> url.addQueryParameter("nk_genres[$index]", genre.id) }
    }
}
