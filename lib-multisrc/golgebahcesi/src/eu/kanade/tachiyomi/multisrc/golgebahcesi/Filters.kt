package eu.kanade.tachiyomi.multisrc.golgebahcesi

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

class SortFilter(state: Int = 0) :
    Filter.Select<String>(
        "Sıralama",
        arrayOf("Varsayılan", "En Yeni", "Popüler", "Puan", "A-Z"),
        state,
    ) {
    fun toUriPart() = arrayOf("default", "latest", "popular", "rating", "alphabetical")[state]

    companion object {
        val POPULAR = FilterList(SortFilter(2))
        val LATEST = FilterList(SortFilter(1))
    }
}

class StatusFilter :
    Filter.Select<String>(
        "Durum",
        arrayOf("Tümü", "Devam Ediyor", "Tamamlandı", "Ara Verildi", "Bırakıldı"),
    ) {
    fun toUriPart() = arrayOf(null, "ONGOING", "COMPLETED", "HIATUS", "DROPPED")[state]
}

class TypeFilter :
    Filter.Select<String>(
        "Format",
        arrayOf("Tümü", "Manhwa", "Manhua", "Manga"),
    ) {
    fun toUriPart() = arrayOf(null, "MANHWA", "MANHUA", "MANGA")[state]
}

// The API looks for the name, it finds nothing for most slugs
class GenreFilter(genres: List<String>) :
    Filter.Select<String>(
        "Tür",
        (listOf("Tümü") + genres).toTypedArray(),
    ) {
    fun toUriPart() = values[state].takeIf { state != 0 }
}

class MinChaptersFilter :
    Filter.Text(
        "Minimum Bölüm",
        "",
    )

class CreatorFilter :
    Filter.Text(
        "Yapımcı",
        "",
    )
