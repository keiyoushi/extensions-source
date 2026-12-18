package eu.kanade.tachiyomi.extension.vi.hentaivnreal

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.serialization.Serializable

fun getFilters(genres: List<GenreOption>?): FilterList = FilterList(
    buildList {
        genres
            ?.takeIf { it.isNotEmpty() }
            ?.map { Genre(it.name, it.slug) }
            ?.let { add(GenreFilter(it)) }
        add(StatusFilter())
        add(SortFilter())
        add(TypeFilter())
    },
)

@Serializable
class GenreOption(
    val name: String,
    val slug: String,
)

class Genre(name: String, val slug: String) : Filter.TriState(name) {
    override fun toString() = name
}

class GenreFilter(genres: List<Genre>) : Filter.Group<Genre>("Thể loại", genres)

open class UriPartFilter(displayName: String, private val pairs: Array<Pair<String, String>>, state: Int = 0) : Filter.Select<String>(displayName, pairs.map { it.first }.toTypedArray(), state) {

    fun toUriPart(): String = pairs[state].second
}

class StatusFilter :
    UriPartFilter(
        "Tình trạng",
        arrayOf(
            "Tất cả" to "",
            "Đang tiến hành" to "ongoing",
            "Hoàn thành" to "completed",
        ),
    )

class SortFilter(state: Int = 0) :
    UriPartFilter(
        "Sắp xếp",
        arrayOf(
            "Phù hợp nhất" to "",
            "Mới nhất" to "latest",
            "Cũ nhất" to "oldest",
            "Xem nhiều nhất ngày" to "viewed-day",
            "Xem nhiều nhất tuần" to "viewed-week",
            "Xem nhiều nhất tháng" to "viewed-month",
            "Xem nhiều nhất tất cả" to "most-viewed",
        ),
        state,
    )

class TypeFilter :
    UriPartFilter(
        "Tìm trong",
        arrayOf(
            "Tất cả" to "all",
            "Tên truyện" to "title",
            "Tác giả" to "author",
            "Nhóm dịch" to "translator",
            "Nhân vật" to "character",
            "Doujinshi" to "doujinshi",
        ),
    )
