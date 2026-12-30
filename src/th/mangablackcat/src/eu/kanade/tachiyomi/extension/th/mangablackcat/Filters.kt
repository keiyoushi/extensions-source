package eu.kanade.tachiyomi.extension.th.mangablackcat

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(name: String, private val options: List<Pair<String, String?>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selected: String? get() = options[state].second
}

class TypeFilter :
    SelectFilter(
        "ค้นหาตาม",
        listOf(
            "ทั้งหมด" to null,
            "ชื่อเรื่อง" to "title",
            "ผู้แต่ง" to "author",
            "แท็ก" to "tag",
        ),
    )

class SearchSortFilter :
    SelectFilter(
        "เรียงผลการค้นหา",
        listOf(
            "เกี่ยวข้อง" to null,
            "ใหม่สุด" to "newest",
            "ยอดนิยม" to "popular",
        ),
    )

class SortFilter :
    SelectFilter(
        "จัดเรียง",
        listOf(
            "ยอดนิยม" to "popular",
            "อัพเดทล่าสุด" to "latest",
            "คะแนนสูงสุด" to "rating",
            "A-Z" to "a-z",
        ),
    )

class StatusFilter :
    SelectFilter(
        "สถานะ",
        listOf(
            "ทั้งหมด" to null,
            "กำลังอัพเดท" to "ongoing",
            "จบแล้ว" to "completed",
        ),
    )

class GenreOption(name: String, val id: String) : Filter.CheckBox(name)

class GenreFilter(genres: List<GenreDto>) : Filter.Group<GenreOption>("หมวดหมู่", genres.map { GenreOption(it.name, it.id) }) {
    val checkedIds: List<String> get() = state.filter { it.state }.map { it.id }
}
