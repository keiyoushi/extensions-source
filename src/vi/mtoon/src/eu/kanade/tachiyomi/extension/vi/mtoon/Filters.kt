package eu.kanade.tachiyomi.extension.vi.mtoon

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.utils.firstInstanceOrNull
import kotlinx.serialization.Serializable

@Serializable
class FilterData(
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val teams: List<String> = emptyList(),
    val adultTags: List<String> = emptyList(),
    val adultTeams: List<String> = emptyList(),
)

open class UriPartFilter(
    displayName: String,
    private val vals: Array<Pair<String, String>>,
) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
    fun toUriPart() = vals[state].second
}

class SortFilter :
    UriPartFilter(
        "Sắp xếp theo",
        arrayOf(
            "Mới cập nhật" to "updated",
            "Truyện mới đăng" to "created",
            "Nhiều lượt xem" to "views",
            "Nhiều tim" to "likes",
            "Điểm cao" to "rating",
        ),
    )

class ContentFilter(adult: Boolean) :
    UriPartFilter(
        "Nội dung",
        if (adult) {
            arrayOf("Tất cả" to "all", "Truyện Sex" to "sex", "Truyện 18+" to "adult")
        } else {
            arrayOf("Tất cả" to "all", "Mọi lứa tuổi" to "safe", "Truyện 18+" to "adult")
        },
    )

open class ValueCheckBox(val value: String, name: String) : Filter.CheckBox(name)

class TypeFilter :
    Filter.Group<ValueCheckBox>(
        "Loại",
        listOf(
            ValueCheckBox("manga", "Manga"),
            ValueCheckBox("manhwa", "Manhwa"),
            ValueCheckBox("manhua", "Manhua"),
            ValueCheckBox("comic", "Comic"),
            ValueCheckBox("other", "Khác"),
        ),
    )

class GenreFilter(genres: List<String>) : Filter.Group<ValueCheckBox>("Thể loại", genres.map { ValueCheckBox(it.lowercase(), it) })

class GenreModeFilter : Filter.CheckBox("Một trong số (chỉ cần một thể loại khớp)")

class TagFilter(tags: List<String>) : Filter.Group<ValueCheckBox>("Tag", tags.map { ValueCheckBox(it.lowercase(), it) })

class StatusFilter :
    Filter.Group<ValueCheckBox>(
        "Tình trạng",
        listOf(
            ValueCheckBox("releasing", "Đang ra"),
            ValueCheckBox("completed", "Hoàn thành"),
            ValueCheckBox("hiatus", "Tạm ngưng"),
            ValueCheckBox("upcoming", "Sắp ra"),
        ),
    )

class TeamFilter(teams: List<String>) : Filter.Group<ValueCheckBox>("Nhóm dịch", teams.map { ValueCheckBox(it, it) })

inline fun <reified T : Filter.Group<ValueCheckBox>> FilterList.selectedValues(): List<String> = firstInstanceOrNull<T>()?.state?.filter { it.state }?.map { it.value }.orEmpty()
