@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.id.Luvyaa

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

class SortFilter :
    SelectFilter(
        "Urutkan",
        "sort",
        listOf(
            "Terpopuler" to "popular",
            "Terbaru" to "latest",
            "Rating Tertinggi" to "rating",
            "Chapter Terbanyak" to "chapters",
            "Abjad (A-Z)" to "title",
        ),
    )

class TypeFilter :
    SelectFilter(
        "Tipe",
        "type",
        listOf("Semua" to null, "Manga" to "manga", "Manhwa" to "manhwa", "Manhua" to "manhua"),
    )

class StatusFilter :
    SelectFilter(
        "Status",
        "status",
        listOf(
            "Semua" to null,
            "Ongoing" to "ongoing",
            "Tamat" to "completed",
            "Hiatus" to "hiatus",
            "Dibatalkan" to "cancelled",
        ),
    )

class OriginFilter :
    SelectFilter(
        "Sumber",
        "isProject",
        listOf("Semua" to null, "Project Luvyaa" to "true", "Mirror" to "false"),
    )

class AdultFilter :
    SelectFilter(
        "Konten 18+",
        "isNsfw",
        listOf("Semua" to null, "Hanya 18+" to "true", "Tanpa 18+" to "false"),
    )

class AccessFilter :
    SelectFilter(
        "Akses Komik",
        "isPremium",
        listOf("Semua" to null, "Gratis" to "false", "Berbayar / Koin" to "true"),
    )

open class TextFilter(name: String, private val parameter: String) :
    Filter.Text(name),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        if (state.isNotEmpty()) url.addQueryParameter(parameter, state)
    }
}

class AuthorFilter : TextFilter("Pengarang", "author")

class ArtistFilter : TextFilter("Ilustrator", "artist")

class GenreModeFilter :
    SelectFilter(
        "Mode Multi-Genre",
        "genreMode",
        listOf("Salah Satu (OR)" to "or", "Semua Terpilih (AND)" to "and"),
    )

class GenreOption(val genre: GenreDto) : Filter.CheckBox(genre.name)

class GenreFilter(genres: List<GenreDto>) :
    Filter.Group<GenreOption>("Genre", genres.map { GenreOption(it) }),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        val selected = state.filter { it.state }
        if (selected.isNotEmpty()) url.addQueryParameter("genres", selected.joinToString(",") { it.genre.slug })
    }
}
