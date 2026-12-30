package eu.kanade.tachiyomi.extension.th.mangathaiplus

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

fun getFilters(genres: List<GenreDto>?) = FilterList(listOfNotNull(TypeFilter(), StatusFilter(), genres?.let(::GenreFilter)))

interface MangaFilter {
    fun accepts(manga: MangaDto): Boolean
}

class TypeFilter :
    Filter.Select<String>("ประเภท", arrayOf("ทั้งหมด", "มังงะญี่ปุ่น", "มังงะเกาหลี", "มังงะจีน", "เว็บตูน")),
    MangaFilter {
    override fun accepts(manga: MangaDto) = when (state) {
        1 -> manga.type == "manga"
        2 -> manga.type == "manhwa"
        3 -> manga.type == "manhua"
        // The site lists every colored series here
        4 -> manga.isColored
        else -> true
    }
}

class StatusFilter :
    Filter.Select<String>("สถานะ", arrayOf("ทั้งหมด", "รอตอนถัดไป", "จบแล้ว")),
    MangaFilter {
    override fun accepts(manga: MangaDto) = when (state) {
        1 -> manga.status == "ongoing"
        2 -> manga.status == "completed"
        else -> true
    }
}

class GenreOption(name: String, val slug: String) : Filter.TriState(name)

class GenreFilter(genres: List<GenreDto>) :
    Filter.Group<GenreOption>("แนว", genres.map { GenreOption(it.name, it.slug) }),
    MangaFilter {
    override fun accepts(manga: MangaDto) = state.all { it.isIgnored() || it.isIncluded() == (it.slug in manga.genres) }
}
