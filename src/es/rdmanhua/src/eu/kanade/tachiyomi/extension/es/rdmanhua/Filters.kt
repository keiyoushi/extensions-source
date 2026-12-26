package eu.kanade.tachiyomi.extension.es.rdmanhua

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

/** The site keeps its adult series in a catalogue of their own. */
class SectionFilter : Filter.Select<String>("Sección", arrayOf("Principal", "+18")) {
    val path get() = if (state == 0) "manga" else "adulto"
}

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

class SortFilter(state: Int = 0) :
    SelectFilter(
        "Ordenar",
        "sort",
        listOf(
            "Más recientes" to "",
            "Más vistos" to "views",
            "Mejor valorados" to "rating",
            "Orden A-Z" to "title",
        ),
        state,
    ) {
    companion object {
        const val POPULAR = 1
    }
}

class TypeFilter :
    SelectFilter(
        "Tipo",
        "type",
        listOf(
            "Todos los tipos" to "",
            "Manga" to "manga",
            "Manhwa" to "manhwa",
            "Manhua" to "manhua",
        ),
    )

class GenreFilter(genres: Map<String, String>) :
    Filter.Group<GenreFilter.Genre>("Géneros", genres.map { Genre(it.key, it.value) }),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) = state.filter { it.state }.forEach { url.addQueryParameter("genres", it.slug) }

    class Genre(name: String, val slug: String) : Filter.CheckBox(name)
}
