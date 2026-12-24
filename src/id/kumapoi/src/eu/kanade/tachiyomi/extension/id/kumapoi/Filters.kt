package eu.kanade.tachiyomi.extension.id.kumapoi

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

abstract class SelectFilter(
    name: String,
    private val param: String,
    private val options: Array<String>,
) : Filter.Select<String>(name, arrayOf("Semua", *options)) {
    fun addTo(url: HttpUrl.Builder) {
        if (state != 0) url.addQueryParameter(param, options[state - 1])
    }
}

class TypeFilter : SelectFilter("Tipe", "type", arrayOf("Manhwa", "Manga", "Manhua", "Doujinshi"))

class StatusFilter : SelectFilter("Status", "status", arrayOf("Ongoing", "Completed", "Hiatus"))

class GenreFilter(genres: Array<String>) : SelectFilter("Genre", "genre", genres)
