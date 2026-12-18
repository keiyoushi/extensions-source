package eu.kanade.tachiyomi.extension.es.ritto

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import okhttp3.HttpUrl

interface UrlFilter {
    fun addToUrl(url: HttpUrl.Builder)
}

open class SelectFilter(
    name: String,
    private val parameter: String,
    private val options: List<Pair<String, String?>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        options[state].second?.let { url.addQueryParameter(parameter, it) }
    }
}

class SortFilter :
    SelectFilter(
        "Ordenar por",
        "orden",
        listOf(
            "Más vistas" to "vistas",
            "Actualizadas recientemente" to "reciente",
            "Recién agregadas" to "nuevas",
            "Más favoritas" to "favoritos",
            "Título (A–Z)" to "titulo",
        ),
    )

class TypeFilter :
    SelectFilter(
        "Tipo",
        "tipo",
        listOf(
            "Todo" to null,
            "Manga" to "MANGA",
            "Manhwa" to "MANHWA",
            "Manhua" to "MANHUA",
            "One-shot" to "ONE_SHOT",
            "Doujinshi" to "DOUJINSHI",
            "OEL" to "OEL",
            "Otro" to "OTRO",
        ),
    )

class StatusFilter :
    SelectFilter(
        "Estado",
        "estado",
        listOf(
            "Todos" to null,
            "En emisión" to "EN_EMISION",
            "Finalizado" to "FINALIZADO",
            "Pausado" to "PAUSADO",
            "Cancelado" to "CANCELADO",
        ),
    )

class YearFilter(name: String, private val parameter: String) :
    Filter.Text(name),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        if (state.isNotEmpty()) url.addQueryParameter(parameter, state)
    }
}

class FlagFilter(name: String, private val parameter: String) :
    Filter.CheckBox(name),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        if (state) url.addQueryParameter(parameter, "true")
    }
}

private fun List<FilterOptionDto>.toOptions(all: String): List<Pair<String, String?>> = listOf(all to null) + map { it.toOption() }

fun getFilters(data: FilterDataDto?) = FilterList(
    buildList {
        add(SortFilter())
        add(TypeFilter())
        add(StatusFilter())
        data?.let {
            add(SelectFilter("Género", "genero", it.generos.toOptions("Todos")))
            add(SelectFilter("Categoría", "categoria", it.categorias.toOptions("Todas")))
            add(SelectFilter("Etiqueta", "etiqueta", it.labels().toOptions("Todas")))
        }
        add(YearFilter("Desde el año", "anioDesde"))
        add(YearFilter("Hasta el año", "anioHasta"))
        add(FlagFilter("Solo con capítulos", "soloConCapitulos"))
        add(FlagFilter("Solo originales de Ritto", "esOriginal"))
        add(FlagFilter("Solo destacadas", "destacada"))
    },
)
