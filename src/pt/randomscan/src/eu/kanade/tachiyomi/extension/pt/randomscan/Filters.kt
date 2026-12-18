package eu.kanade.tachiyomi.extension.pt.randomscan

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

open class QueryFilter(
    name: String,
    private val param: String,
    private val options: List<Pair<String, String?>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    fun addTo(url: HttpUrl.Builder) {
        options[state].second?.let { url.addQueryParameter(param, it) }
    }
}

class SortFilter :
    QueryFilter(
        "Ordenar por",
        "order",
        listOf(
            "Rank" to "rank",
            "Data de adição" to null,
        ),
    )

class StatusFilter :
    QueryFilter(
        "Status",
        "status",
        listOf("Todos" to null) + listOf("Em Lançamento", "Finalizado", "Hiato", "Dropado", "Cancelada").map { it to it },
    )

class GenreFilter :
    QueryFilter(
        "Gênero",
        "category",
        listOf("Todos" to null) + listOf(
            "Ação" to "1",
            "Adulto" to "20",
            "Apocalíptico" to "47",
            "Artes Marciais" to "7",
            "Aventura" to "10",
            "Bullying" to "53",
            "Comédia" to "12",
            "Cultivo" to "21",
            "Drama" to "3",
            "Escolar" to "13",
            "Esporte" to "54",
            "Esportes" to "55",
            "Fantasia" to "2",
            "Gore" to "43",
            "Harém" to "14",
            "Histórico" to "15",
            "Horror" to "30",
            "Isekai" to "28",
            "Magia" to "9",
            "Mistério" to "33",
            "Monstros" to "42",
            "Psicológico" to "39",
            "Reencarnação" to "6",
            "Regressão" to "50",
            "Romance" to "8",
            "Sci-Fi" to "40",
            "Seinen" to "45",
            "Shoujo" to "17",
            "Shounen" to "4",
            "Sistema" to "49",
            "Slice of Life" to "16",
            "Sobrenatural" to "5",
            "Super Poderes" to "11",
            "Suspense" to "31",
            "Terror" to "44",
        ),
    )
