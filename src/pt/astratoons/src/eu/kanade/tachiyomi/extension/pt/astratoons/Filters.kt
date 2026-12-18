package eu.kanade.tachiyomi.extension.pt.astratoons

import eu.kanade.tachiyomi.source.model.Filter

internal class CheckBox(name: String, val value: String) : Filter.CheckBox(name)

private val SORTS = arrayOf(
    "Mais vistas" to "vistas",
    "Atualizadas agora" to "atualizadas",
    "Adicionadas recentemente" to "novas",
    "Melhor nota" to "nota",
    "Mais capítulos" to "capitulos",
    "Título (A-Z)" to "az",
    "Título (Z-A)" to "za",
)

internal class SortFilter(default: String) : Filter.Select<String>("Ordenar por", SORTS.map { it.first }.toTypedArray(), SORTS.indexOfFirst { it.second == default }) {
    fun toQuery() = SORTS[state].second
}

private val TYPES = arrayOf(
    "Todos" to null,
    "Manhwa" to "MH",
    "Manhua" to "MU",
    "Webtoon" to "WT",
)

internal class TypeFilter : Filter.Select<String>("Tipo", TYPES.map { it.first }.toTypedArray()) {
    fun toQuery() = TYPES[state].second
}

internal class StatusFilter :
    Filter.Group<CheckBox>(
        "Status",
        listOf(
            CheckBox("Em andamento", "OG"),
            CheckBox("Completo", "CP"),
            CheckBox("Hiato", "HT"),
            CheckBox("Cancelado", "CL"),
        ),
    )

internal class GenreFilter :
    Filter.Group<CheckBox>(
        "Gêneros",
        listOf(
            CheckBox("Artes Marciais", "artes-marciais"),
            CheckBox("Aventura", "aventura"),
            CheckBox("Ação", "acao"),
            CheckBox("Comedia", "comedia"),
            CheckBox("Crime", "crime"),
            CheckBox("Cultivo", "cultivo"),
            CheckBox("Dança", "danca"),
            CheckBox("Drama", "drama"),
            CheckBox("Ecchi", "ecchi"),
            CheckBox("Esporte", "esporte"),
            CheckBox("Fantasia", "fantasia"),
            CheckBox("Harem", "harem"),
            CheckBox("Histórico", "historico"),
            CheckBox("Isekai", "isekai"),
            CheckBox("Iskai", "iskai"),
            CheckBox("Magia", "magia"),
            CheckBox("Misterio", "misterio"),
            CheckBox("Monstros", "monstros"),
            CheckBox("Murim", "murim"),
            CheckBox("Reencarnação", "reencarnacao"),
            CheckBox("Regressão", "regressao"),
            CheckBox("Romance", "romance"),
            CheckBox("Sci-fi", "sci-fi"),
            CheckBox("Seinen", "seinen"),
            CheckBox("Shounen", "shounen"),
            CheckBox("Silence", "silence"),
            CheckBox("Slice of Life", "slice-of-life"),
            CheckBox("Sobrenatural", "sobrenatural"),
            CheckBox("Super poderes", "super-poderes"),
            CheckBox("Suspense", "suspense"),
            CheckBox("Tragédia", "tragedia"),
            CheckBox("Troca de gênero", "troca-de-genero"),
            CheckBox("Viagem no tempo", "viagem-no-tempo"),
            CheckBox("Vida cotidiana", "vida-cotidiana"),
            CheckBox("Vida escolar", "vida-escolar"),
        ),
    )
