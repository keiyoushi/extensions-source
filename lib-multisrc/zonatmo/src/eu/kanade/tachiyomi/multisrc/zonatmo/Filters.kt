package eu.kanade.tachiyomi.multisrc.zonatmo

import eu.kanade.tachiyomi.source.model.Filter

class SortFilter : Filter.Sort("Ordenar por", SORTS.keys.toTypedArray(), Selection(0, false)) {
    val orderBy get() = SORTS.values.elementAt(state!!.index)
    val order get() = if (state!!.ascending) "asc" else "desc"
}

class TermFilter(name: String, val parameter: String, terms: Map<Int, String>) :
    Filter.Group<TermCheckBox>(
        name,
        terms.entries.groupBy({ it.value }, { it.key }).map { (term, ids) -> TermCheckBox(term, ids) },
    )

class TermCheckBox(name: String, val ids: List<Int>) : Filter.CheckBox(name)

class EroticFilter : Filter.TriState("Erótico")

private val SORTS = mapOf(
    "Actualizado recientemente" to "last_chapter_date",
    "Agregado recientemente" to "manga_id",
    "Nombre" to "title",
    "Puntuación" to "score",
    "Capítulos" to "total_chapters",
    "Total de imágenes" to "total_images",
    "Año de inicio" to "year_start",
    "Año de fin" to "year_end",
)

// The site has some terms twice, under two ids
val TYPES = mapOf(
    207 to "Doujinshi",
    14 to "Manga",
    31 to "Manhua",
    87 to "Manhwa",
    214 to "Novela",
    12920 to "Novela",
    976 to "OEL",
    12312 to "One shot",
    12919 to "One shot",
)

val DEMOGRAPHIES = mapOf(
    55 to "Josei",
    633 to "Kodomo",
    45 to "Seinen",
    20 to "Shoujo",
    13 to "Shounen",
)

val STATUSES = mapOf(
    12 to "Publicándose",
    12856 to "Publicándose",
    12866 to "Publicándose",
    12869 to "Publicándose",
    19 to "Finalizado",
    12874 to "Finalizado",
    174 to "Pausado",
    12922 to "Pausado",
    198 to "Cancelado",
)

val GENRES = mapOf(
    12870 to "+18",
    12915 to "Academia",
    2 to "Acción",
    12871 to "Adulto",
    12925 to "Amigos con derechos",
    12923 to "Amigos de la infancia",
    6198 to "Animación",
    861 to "Apocalíptico",
    26 to "Artes Marciales",
    12928 to "AV",
    3 to "Aventura",
    103 to "Boys Love",
    356 to "Ciberpunk",
    21 to "Ciencia Ficción",
    4 to "Comedia",
    41 to "Crimen",
    12867 to "Cultivo",
    88 to "Demonios",
    37 to "Deporte",
    15 to "Drama",
    32 to "Ecchi",
    12878 to "Ejercito",
    1168 to "Extranjero",
    1027 to "Familia",
    5 to "Fantasia",
    183 to "Género Bender",
    22 to "Girls Love",
    181 to "Gore",
    1109 to "Guerra",
    8 to "Harem",
    81 to "Historia",
    12892 to "Historias cortas",
    12930 to "Hombres lobo",
    82 to "Horror",
    12895 to "Isekai",
    12872 to "Josei",
    12929 to "Madrastra",
    12932 to "Madre e hija",
    6 to "Magia",
    144 to "Mecha",
    12860 to "Milf",
    342 to "Militar",
    40 to "Misterio",
    12933 to "Mujer casada",
    12926 to "Mujer mayor",
    403 to "Musica",
    219 to "Niños",
    12924 to "NTR",
    141 to "Oeste",
    12931 to "Pareja casada",
    820 to "Parodia",
    111 to "Policiaco",
    12918 to "Primer amor",
    36 to "Psicológico",
    147 to "Realidad",
    27 to "Realidad Virtual",
    33 to "Recuentos de la vida",
    60 to "Reencarnación",
    12927 to "Relacion secreta",
    16 to "Romance",
    99 to "Samurái",
    12885 to "shōnen",
    12863 to "Sin Censura",
    12868 to "Sistema de Niveles",
    12904 to "Smut",
    7 to "Sobrenatural",
    116 to "Superpoderes",
    112 to "Supervivencia",
    470 to "Telenovela",
    49 to "Thriller",
    46 to "Tragedia",
    1464 to "Traps",
    12921 to "Universidad",
    345 to "Vampiros",
    12891 to "Venganza",
    23 to "Vida Escolar",
    12876 to "Yaoi",
)
