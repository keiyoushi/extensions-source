package eu.kanade.tachiyomi.multisrc.vivicomi

import eu.kanade.tachiyomi.source.model.Filter

open class PathFilter(
    name: String,
    private val options: List<Pair<String, String?>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val path: String? get() = options[state].second
}

class GenreFilter(genres: Map<String, String>) : PathFilter("Thể loại", listOf("Tất cả" to null) + genres.map { it.key to "the-loai/${it.value}" })

class ListFilter :
    PathFilter(
        "Danh sách",
        listOf(
            "Xem nhiều" to "danh-sach/xem-nhieu",
            "Mới cập nhật" to "danh-sach/truyen-moi-cap-nhat",
            "Mới đăng" to "danh-sach/truyen-tranh-moi",
            "Trọn bộ" to "danh-sach/tron-bo",
        ),
    )
