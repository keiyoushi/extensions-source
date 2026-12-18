package eu.kanade.tachiyomi.extension.vi.dede

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

class CategoryFilter :
    Filter.Select<String>(
        "Thể loại",
        arrayOf("Hàn Quốc", "Doujinshi", "Nhật Bản", "COSPLAY", "AI"),
    ) {
    fun toPath(): String = when (state) {
        1 -> "/category/doujinshi"
        2 -> "/category/nhat-ban"
        3 -> "/cosplay"
        4 -> "/category/ai"
        else -> "/category/truyen-tranh-han-quoc"
    }
}

class SortFilter :
    Filter.Select<String>(
        "Sắp xếp",
        arrayOf("Mới nhất", "Xem nhiều"),
        state = 0,
    ) {
    fun toType(): String = if (state == 0) "latest" else "trending"
}

fun getFilters(): FilterList = FilterList(CategoryFilter(), SortFilter())
