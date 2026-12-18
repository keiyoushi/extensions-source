package eu.kanade.tachiyomi.extension.es.shonensemanal

import eu.kanade.tachiyomi.source.model.Filter

class GenreFilter : Filter.Select<String>("Género", arrayOf("Todos", "Shonen", "Seinen")) {
    val genre: String? get() = if (state == 0) null else values[state]
}
