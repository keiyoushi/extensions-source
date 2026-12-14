package eu.kanade.tachiyomi.extension.fr.mangaskai

import eu.kanade.tachiyomi.source.model.Filter

interface EntryFilter {
    fun matches(entry: CatalogueEntry): Boolean
}

class TypeOption(name: String) : Filter.CheckBox(name)

class TypeFilter :
    Filter.Group<TypeOption>("Origine", listOf("Manhwa", "Manhua", "Manga").map(::TypeOption)),
    EntryFilter {
    override fun matches(entry: CatalogueEntry): Boolean {
        val checked = state.filter { it.state }

        return checked.isEmpty() || checked.any { it.name.lowercase() == entry.type }
    }
}

class GenreOption(name: String) : Filter.TriState(name)

class GenreFilter(genres: List<String>) :
    Filter.Group<GenreOption>("Genres", genres.map(::GenreOption)),
    EntryFilter {
    override fun matches(entry: CatalogueEntry) = state.all {
        it.isIgnored() || it.isIncluded() == it.name in entry.genres
    }
}

class StatusFilter :
    Filter.Select<String>("Statut", arrayOf("Tous", "En cours", "Terminé")),
    EntryFilter {
    override fun matches(entry: CatalogueEntry) = state == 0 || entry.isCompleted == (state == 2)
}

class RatingFilter :
    Filter.Select<String>(
        "Note minimum",
        arrayOf("Toutes", "1 étoile et plus", "2 étoiles et plus", "3 étoiles et plus", "4 étoiles et plus", "5 étoiles"),
    ),
    EntryFilter {
    override fun matches(entry: CatalogueEntry) = entry.rating >= state
}

class ChapterMinFilter :
    Filter.Text("Chapitres (min)"),
    EntryFilter {
    override fun matches(entry: CatalogueEntry) = entry.chapterCount >= (state.trim().toIntOrNull() ?: 0)
}

class ChapterMaxFilter :
    Filter.Text("Chapitres (max)"),
    EntryFilter {
    override fun matches(entry: CatalogueEntry) = entry.chapterCount <= (state.trim().toIntOrNull() ?: Int.MAX_VALUE)
}

class SortFilter : Filter.Select<String>("Trier par", SORTS.map { it.first }.toTypedArray()) {
    val selected get() = SORTS[state].second
}

val POPULAR = compareByDescending<CatalogueEntry> { it.weeklyViews }.thenByDescending { it.views }
val LATEST = compareByDescending<CatalogueEntry> { it.updatedAt }

private val SORTS = listOf(
    "Populaires" to POPULAR,
    "Récents" to LATEST,
    "Mieux notés" to compareByDescending<CatalogueEntry> { it.rating }.thenByDescending { it.views },
    "A → Z" to compareBy { it.searchKey },
)
