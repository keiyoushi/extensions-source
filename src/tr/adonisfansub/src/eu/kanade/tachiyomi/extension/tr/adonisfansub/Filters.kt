package eu.kanade.tachiyomi.extension.tr.adonisfansub

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UrlFilter {
    fun addTo(url: HttpUrl.Builder)
}

open class SelectFilter(
    name: String,
    private val parameter: String,
    private val options: List<Pair<String, String>>,
    state: Int = 0,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray(), state),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        val value = options[state].second
        if (value.isNotEmpty()) url.addQueryParameter(parameter, value)
    }
}

class OrderFilter(state: Int = 0) :
    SelectFilter(
        "Sırala",
        "order",
        listOf(
            "Son güncellenen" to "",
            "En popüler" to "popular",
            "En yüksek puan" to "rating",
            "Yeni eklenen" to "latest",
            "A-Z" to "title",
            "Z-A" to "titlereverse",
        ),
        state,
    ) {
    companion object {
        const val POPULAR = 1
    }
}

class TypeFilter :
    SelectFilter(
        "Format",
        "type",
        listOf(
            "Tümü" to "",
            "Manga" to "Manga",
            "Manhwa" to "Manhwa",
            "Manhua" to "Manhua",
            "Çizgi Roman" to "Comic",
        ),
    )

class StatusFilter :
    SelectFilter(
        "Durum",
        "status",
        listOf(
            "Tümü" to "",
            "Devam Ediyor" to "Ongoing",
            "Tamamlandı" to "Completed",
            "Ara Verdi" to "Hiatus",
            "Bırakıldı" to "Dropped",
        ),
    )

class GenreFilter(genres: Map<String, String>) :
    Filter.Group<GenreFilter.Genre>("Türler", genres.map { Genre(it.key, it.value) }),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) = state.forEach {
        when {
            it.isIncluded() -> url.addQueryParameter("genre[]", it.slug)
            it.isExcluded() -> url.addQueryParameter("exclude_genre[]", it.slug)
        }
    }

    class Genre(name: String, val slug: String) : Filter.TriState(name)
}
