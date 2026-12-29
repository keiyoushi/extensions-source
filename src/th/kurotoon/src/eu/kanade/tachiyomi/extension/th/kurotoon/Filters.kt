package eu.kanade.tachiyomi.extension.th.kurotoon

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UrlFilter {
    fun addTo(url: HttpUrl.Builder)
}

class SortFilter :
    Filter.Sort("เรียงตาม", SORTS.map { it.first }.toTypedArray(), Selection(0, false)),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        val (index, ascending) = state ?: return
        url.addQueryParameter("sort", SORTS[index].second)
        url.addQueryParameter("order", if (ascending) "asc" else "desc")
    }
}

open class SelectFilter(name: String, private val parameter: String, private val options: List<Pair<String, String>>) :
    Filter.Select<String>(name, options.map { it.first }.toTypedArray()),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        url.addQueryParameter(parameter, options[state].second)
    }
}

class StatusFilter :
    SelectFilter(
        "สถานะ",
        "status",
        listOf(
            "ทั้งหมด" to "",
            "กำลังเผยแพร่" to "Ongoing",
            "จบแล้ว" to "Completed",
            "หยุดพักชั่วคราว" to "Hiatus",
            "ยกเลิก" to "Cancelled",
        ),
    )

class TypeFilter :
    SelectFilter(
        "ประเภท",
        "type",
        listOf(
            "ทั้งหมด" to "",
            "Manga" to "Manga",
            "Manhwa" to "Manhwa",
            "Manhua" to "Manhua",
        ),
    )

class GenreCheckBox(val option: GenreOption) : Filter.TriState(option.label)

class GenreFilter(options: List<GenreOption>) :
    Filter.Group<GenreCheckBox>("แนว", options.map { GenreCheckBox(it) }),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        url.addQueryParameter("genre", state.filter { it.isIncluded() }.joinToString(",") { it.option.value })
        url.addQueryParameter("exclude_genre", state.filter { it.isExcluded() }.joinToString(",") { it.option.value })
    }
}

private val SORTS = listOf(
    "อัปเดตล่าสุด" to "updatedAt",
    "วันที่สร้าง" to "createdAt",
    "ชื่อเรื่อง" to "title",
    "ยอดเข้าชม" to "views",
)
