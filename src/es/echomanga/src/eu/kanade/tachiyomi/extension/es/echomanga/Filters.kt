package eu.kanade.tachiyomi.extension.es.echomanga

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

fun getFilters() = FilterList(
    GenreFilter("Géneros", getGenres()),
    TypeFilter("Tipos", getTypes()),
    StatusFilter("Estados", getStatuses()),
    SortByFilter("Ordenar por", getSortOptions()),
)

private fun getGenres() = arrayOf(
    Pair("Todos los géneros", ""),
    Pair("+15", "+15"),
    Pair("+18", "+18"),
    Pair("Acción", "Acción"),
    Pair("Acoso", "Acoso"),
    Pair("Apocalíptico", "Apocalíptico"),
    Pair("Artes marciales", "Artes marciales"),
    Pair("Aventura", "Aventura"),
    Pair("Basada en novela", "Basada en novela"),
    Pair("Ceo", "Ceo"),
    Pair("Ciencia ficción", "Ciencia ficción"),
    Pair("Comedia", "Comedia"),
    Pair("Cultivo", "Cultivo"),
    Pair("Demonios", "Demonios"),
    Pair("Deporte", "Deporte"),
    Pair("Drama", "Drama"),
    Pair("Ecchi", "Ecchi"),
    Pair("Empresa", "Empresa"),
    Pair("Escolar", "Escolar"),
    Pair("Escuela", "Escuela"),
    Pair("Fantasía", "Fantasía"),
    Pair("Gender bende", "Gender bende"),
    Pair("God", "God"),
    Pair("Guerra", "Guerra"),
    Pair("Harem", "Harem"),
    Pair("Harem inverso", "Harem inverso"),
    Pair("Historias cortas", "Historias cortas"),
    Pair("Histórico", "Histórico"),
    Pair("Horror", "Horror"),
    Pair("Idols", "Idols"),
    Pair("Isekai", "Isekai"),
    Pair("Josei", "Josei"),
    Pair("Juego otome", "Juego otome"),
    Pair("Magia", "Magia"),
    Pair("Manhua", "Manhua"),
    Pair("Manhwa", "Manhwa"),
    Pair("Mascotas", "Mascotas"),
    Pair("Misterio", "Misterio"),
    Pair("Murim", "Murim"),
    Pair("Nobleza", "Nobleza"),
    Pair("Oficina", "Oficina"),
    Pair("Op", "Op"),
    Pair("Psicológico", "Psicológico"),
    Pair("Reencarnación", "Reencarnación"),
    Pair("Regresion", "Regresion"),
    Pair("Retornado", "Retornado"),
    Pair("Romance", "Romance"),
    Pair("Seinen", "Seinen"),
    Pair("Shoujo", "Shoujo"),
    Pair("Shounen", "Shounen"),
    Pair("Simbiosis", "Simbiosis"),
    Pair("Sistema", "Sistema"),
    Pair("Sobrenatural", "Sobrenatural"),
    Pair("Supervivencia", "Supervivencia"),
    Pair("Suspenso", "Suspenso"),
    Pair("Transmigración", "Transmigración"),
    Pair("Universidad", "Universidad"),
    Pair("Vampiro", "Vampiro"),
    Pair("Venganza", "Venganza"),
    Pair("Vida cotidiana", "Vida cotidiana"),
    Pair("Vida escolar", "Vida escolar"),
    Pair("Yuri", "Yuri"),
)

private fun getTypes() = arrayOf(
    Pair("Todos los tipos", ""),
    Pair("Manhwa", "manhwa"),
    Pair("Manga", "manga"),
    Pair("Manhua", "manhua"),
    Pair("Cómic", "comic"),
)

private fun getStatuses() = arrayOf(
    Pair("Todos los estados", ""),
    Pair("En emisión", "on_going"),
    Pair("Finalizado", "completed"),
    Pair("En pausa / Cancelado", "canceled"),
)

private fun getSortOptions() = arrayOf(
    Pair("Más Vistos", "views"),
    Pair("Recién agregados", "new"),
    Pair("Actualizado recientemente", "recent"),
    Pair("Más marcados", "bookmarks"),
)

class GenreFilter(title: String, list: Array<Pair<String, String>>) : UriPartFilter(title, list)

class TypeFilter(title: String, list: Array<Pair<String, String>>) : UriPartFilter(title, list)

class StatusFilter(title: String, list: Array<Pair<String, String>>) : UriPartFilter(title, list)

class SortByFilter(title: String, list: Array<Pair<String, String>>) : UriPartFilter(title, list)

open class UriPartFilter(displayName: String, val vals: Array<Pair<String, String>>) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
    fun toUriPart() = vals[state].second
}
