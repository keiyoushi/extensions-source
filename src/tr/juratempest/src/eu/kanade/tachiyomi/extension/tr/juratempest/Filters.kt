package eu.kanade.tachiyomi.extension.tr.juratempest

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UrlFilter {
    fun addTo(url: HttpUrl.Builder)
}

open class SelectFilter(
    name: String,
    private val parameter: String,
    private val options: List<Pair<String, String?>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        options[state].second?.let { url.addQueryParameter(parameter, it) }
    }
}

open class TextFilter(name: String, private val parameter: String) :
    Filter.Text(name),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        if (state.isNotBlank()) url.addQueryParameter(parameter, state.trim())
    }
}

class SortFilter :
    SelectFilter(
        "Sırala",
        "sort",
        listOf(
            "En çok görüntülenen" to "popular",
            "Son güncelleme" to "latest",
            "En yüksek puanlı" to "rating",
            "En yeni" to "new",
            "A–Z" to "title",
        ),
    )

class GenreOption(name: String, val slug: String) : Filter.TriState(name)

class GenreFilter(genres: List<GenreDto>) :
    Filter.Group<GenreOption>("Etiketler", genres.map { GenreOption(it.turkishName, it.slug) }),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        val included = state.filter { it.isIncluded() }
        val excluded = state.filter { it.isExcluded() }
        if (included.isNotEmpty()) url.addQueryParameter("genre", included.joinToString(",") { it.slug })
        if (excluded.isNotEmpty()) url.addQueryParameter("xgenre", excluded.joinToString(",") { it.slug })
    }
}

class IncludeModeFilter : SelectFilter("Dahil edilen etiketler", "gmode", listOf("Hepsi" to null, "Herhangi biri" to "any"))

class ExcludeModeFilter : SelectFilter("Hariç tutulan etiketler", "xmode", listOf("Herhangi biri" to null, "Hepsi" to "all"))

class StatusFilter : SelectFilter("Yayın durumu", "status", listOf("Hepsi" to null) + statusNames.map { it.value to it.key })

class DemographicFilter : SelectFilter("Hedef kitle", "demo", listOf("Hepsi" to null) + demographicNames.map { it.value to it.key })

class RatingFilter : SelectFilter("Önerilen yaş grubu", "rating", listOf("Hepsi" to null) + ageRatingNames.map { it.value to it.key })

class OriginFilter :
    SelectFilter(
        "Orijinal dil",
        "kind",
        listOf(
            "Tüm diller" to null,
            "Japonca" to "manga",
            "Korece" to "manhwa,webtoon",
            "Çince" to "manhua",
            "İngilizce" to "comic",
        ),
    )

class YearFilter : TextFilter("Yayın yılı", "year")

class AuthorFilter : TextFilter("Yazar", "author")

class ArtistFilter : TextFilter("Çizer", "artist")
