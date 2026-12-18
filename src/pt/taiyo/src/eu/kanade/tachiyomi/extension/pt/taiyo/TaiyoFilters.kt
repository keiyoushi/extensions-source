package eu.kanade.tachiyomi.extension.pt.taiyo

import eu.kanade.tachiyomi.source.model.Filter

class SortOption(val label: String, val field: String, val order: String)

val SORT_OPTIONS = listOf(
    SortOption("Popularidade", "libraryCount", "desc"),
    SortOption("Atualizados recentemente", "updatedAt", "desc"),
    SortOption("Adicionados recentemente", "createdAt", "desc"),
    SortOption("Mais capítulos", "chapterCount", "desc"),
    SortOption("Título (A-Z)", "mainTitle", "asc"),
)

class SortFilter(selection: Int = 0) :
    Filter.Sort(
        "Ordenar por",
        SORT_OPTIONS.map { it.label }.toTypedArray(),
        Selection(selection, ascending = false),
    )

class CheckOption(name: String, val value: String, state: Boolean = false) : Filter.CheckBox(name, state)

class ContentRatingFilter :
    Filter.Group<CheckOption>(
        "Classificação indicativa",
        listOf(
            CheckOption("Seguro (Normal)", "NORMAL"),
            CheckOption("Sugestivo", "SUGGESTIVE"),
            CheckOption("NSFW (+18)", "NSFW"),
            CheckOption("NSFL", "NSFL"),
        ),
    )

class TypeFilter :
    Filter.Group<CheckOption>(
        "Tipo",
        listOf(
            CheckOption("Mangá", "MANGA"),
            CheckOption("Manhwa", "MANHWA"),
            CheckOption("Manhua", "MANHUA"),
            CheckOption("Light Novel", "LIGHT_NOVEL"),
            CheckOption("Outro", "OTHER"),
        ),
    )

class StatusFilter :
    Filter.Group<CheckOption>(
        "Status",
        listOf(
            CheckOption("Em lançamento", "RELEASING"),
            CheckOption("Finalizado", "FINISHED"),
            CheckOption("Não lançado", "NOT_YET_RELEASED"),
            CheckOption("Hiato", "HIATUS"),
            CheckOption("Cancelado", "CANCELLED"),
        ),
    )

class DemographyFilter :
    Filter.Group<CheckOption>(
        "Demografia",
        listOf(
            CheckOption("Shounen", "SHOUNEN"),
            CheckOption("Shoujo", "SHOUJO"),
            CheckOption("Seinen", "SEINEN"),
            CheckOption("Josei", "JOSEI"),
        ),
    )
