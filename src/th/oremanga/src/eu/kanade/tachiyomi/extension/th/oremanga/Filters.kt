package eu.kanade.tachiyomi.extension.th.oremanga

import eu.kanade.tachiyomi.source.model.Filter

open class UriPartFilter(name: String, private val vals: Array<Pair<String, String>>) : Filter.Select<String>(name, vals.map { it.first }.toTypedArray()) {
    val selected get() = vals[state].second
}

class SortFilter :
    UriPartFilter(
        "เรียงตาม",
        arrayOf(
            "ยอดนิยม" to "popular",
            "อัปเดตล่าสุด" to "latest",
        ),
    )

class TypeFilter :
    UriPartFilter(
        "ประเภท",
        arrayOf(
            "ทั้งหมด" to "",
            "Manga" to "manga",
            "Manhwa" to "manhwa",
            "Manhua" to "manhua",
        ),
    )

class StatusFilter :
    UriPartFilter(
        "สถานะ",
        arrayOf(
            "ทั้งหมด" to "",
            "กำลังดำเนินการ" to "ongoing",
            "จบแล้ว" to "completed",
        ),
    )

class Genre(val slug: String, name: String) : Filter.CheckBox(name)

class GenreFilter(genres: List<Genre>) : Filter.Group<Genre>("หมวดหมู่", genres)
