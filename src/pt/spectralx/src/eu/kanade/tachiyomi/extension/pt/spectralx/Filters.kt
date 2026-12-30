package eu.kanade.tachiyomi.extension.pt.spectralx

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface QueryFilter {
    fun addTo(url: HttpUrl.Builder)
}

class SortFilter :
    Filter.Sort("Ordenar por", SORTS.map { it.first }.toTypedArray(), Selection(0, false)),
    QueryFilter {
    override fun addTo(url: HttpUrl.Builder) {
        val selection = state!!
        url.addQueryParameter("sort", SORTS[selection.index].second)
        url.addQueryParameter("dir", if (selection.ascending) "asc" else "desc")
    }

    companion object {
        private val SORTS = listOf(
            "Visualizações" to "popular",
            "Atualização" to "latest",
            "Último lançamento" to "lancamento",
            "Adicionado" to "new",
            "Título" to "title",
            "Avaliação" to "rating",
            "Ano" to "year",
            "Capítulos" to "chapters",
        )
    }
}

open class SelectFilter(name: String, private val parameter: String, private val options: List<Pair<String, String?>>) :
    Filter.Select<String>(name, options.map { it.first }.toTypedArray()),
    QueryFilter {
    override fun addTo(url: HttpUrl.Builder) {
        options[state].second?.let { url.addQueryParameter(parameter, it) }
    }
}

class FormatFilter :
    SelectFilter(
        "Tipo de obra",
        "formato",
        listOf("Todos" to null, "Manhwas" to "manhwa", "Pornhwas" to "pornhwa"),
    )

class NewChapterFilter :
    SelectFilter(
        "Lançamento novo em",
        "novo",
        listOf("Qualquer" to null, "24 horas" to "1", "7 dias" to "7", "30 dias" to "30", "3 meses" to "90"),
    )

class RatingFilter :
    SelectFilter(
        "Nota mínima",
        "nota",
        listOf("Qualquer" to null, "3+" to "3", "4+" to "4", "4.5+" to "4.5"),
    )

class LetterFilter :
    SelectFilter(
        "Letra inicial",
        "letra",
        listOf("Todas" to null, "#" to "#") + ('A'..'Z').map { it.toString() to it.lowercase() },
    )

class TextFilter(name: String, private val parameter: String) :
    Filter.Text(name),
    QueryFilter {
    override fun addTo(url: HttpUrl.Builder) {
        if (state.isNotEmpty()) url.addQueryParameter(parameter, state)
    }
}

class StatusOption(name: String, val value: String) : Filter.CheckBox(name)

class StatusFilter :
    Filter.Group<StatusOption>(
        "Status",
        listOf(
            StatusOption("Em Andamento", "ongoing"),
            StatusOption("Completo", "completed"),
            StatusOption("Hiato", "hiatus"),
        ),
    ),
    QueryFilter {
    override fun addTo(url: HttpUrl.Builder) {
        state.filter { it.state }.forEach { url.addQueryParameter("status", it.value) }
    }
}

class GenreModeFilter :
    SelectFilter(
        "Com vários gêneros",
        "modo",
        listOf("E (todos)" to null, "OU (qualquer)" to "ou"),
    )

class GenreOption(name: String, val slug: String) : Filter.TriState(name)

class GenreFilter(genres: List<Pair<String, String>>) :
    Filter.Group<GenreOption>("Gêneros", genres.map { (name, slug) -> GenreOption(name, slug) }),
    QueryFilter {
    override fun addTo(url: HttpUrl.Builder) {
        state.forEach {
            when {
                it.isIncluded() -> url.addQueryParameter("genre", it.slug)
                it.isExcluded() -> url.addQueryParameter("sem", it.slug)
            }
        }
    }
}
