package eu.kanade.tachiyomi.extension.ar.mangarabi

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import okhttp3.HttpUrl

val TYPES = mapOf(
    "manga" to "مانجا",
    "manhwa" to "مانهوا",
    "manhua" to "مانها",
    "webtoon" to "ويبتون",
    "comic" to "كوميكس",
)

fun getFilters(genres: List<GenreDto>?) = FilterList(
    listOfNotNull(
        Filter.Header("البحث بالاسم يتجاهل الفلاتر"),
        SortFilter(),
        TypeFilter(),
        StatusFilter(),
        genres?.let(::GenreFilter),
    ),
)

abstract class QueryFilter(
    name: String,
    private val parameter: String,
    private val options: List<Pair<String?, String>>,
) : Filter.Select<String>(name, options.map { it.second }.toTypedArray()) {
    fun addTo(url: HttpUrl.Builder) {
        options[state].first?.let { url.addQueryParameter(parameter, it) }
    }
}

class SortFilter :
    QueryFilter(
        "الترتيب",
        "sort",
        listOf(
            null to "آخر التحديثات",
            "popular" to "الأكثر قراءة",
            "followers" to "الأكثر متابعة",
            "newest" to "الأحدث إضافة",
            "rating" to "الأعلى تقييمًا",
        ),
    )

class TypeFilter : QueryFilter("النوع", "type", listOf(null to "كل الأنواع") + TYPES.toList())

class StatusFilter :
    QueryFilter(
        "الحالة",
        "status",
        listOf(
            null to "كل الحالات",
            "ongoing" to "مستمرة",
            "completed" to "مكتملة",
            "hiatus" to "متوقفة مؤقتًا",
            "cancelled" to "ملغاة",
        ),
    )

class GenreFilter(genres: List<GenreDto>) : QueryFilter("التصنيف", "genre", listOf(null to "كل التصنيفات") + genres.map { it.slug to it.name })
