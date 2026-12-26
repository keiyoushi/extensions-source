package eu.kanade.tachiyomi.extension.ar.iimanga

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UrlFilter {
    fun addToUrl(url: HttpUrl.Builder)
}

private val SORTS = listOf(
    "عدد الأصوات" to "votes",
    "التقييم" to "rating",
    "عدد الفصول" to "chapters",
    "الأحدث" to "created_at",
)

class SortFilter :
    Filter.Sort("الترتيب", SORTS.map { it.first }.toTypedArray(), Selection(0, false)),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        val selection = state!!
        url.addQueryParameter("sort", SORTS[selection.index].second)
        url.addQueryParameter("order", if (selection.ascending) "asc" else "desc")
    }
}

class TriStateOption(name: String, val value: String) : Filter.TriState(name)

class TriStateFilter(
    name: String,
    private val included: String,
    private val excluded: String,
    options: List<Pair<String, String>>,
) : Filter.Group<TriStateOption>(name, options.map { TriStateOption(it.first, it.second) }),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) = state.forEach {
        if (it.isIncluded()) url.addQueryParameter(included, it.value)
        if (it.isExcluded()) url.addQueryParameter(excluded, it.value)
    }
}

class CheckBoxOption(name: String, val value: String) : Filter.CheckBox(name)

class CheckBoxFilter(
    name: String,
    private val parameter: String,
    options: List<Pair<String, String>>,
) : Filter.Group<CheckBoxOption>(name, options.map { CheckBoxOption(it.first, it.second) }),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) = state.forEach {
        if (it.state) url.addQueryParameter(parameter, it.value)
    }
}

class YearFilter :
    Filter.Text("سنة الإصدار"),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        if (state.isNotBlank()) url.addQueryParameter("year", state.trim())
    }
}

class StrictFilter :
    Filter.CheckBox("كل التصنيفات المختارة معًا"),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        if (state) url.addQueryParameter("genreStrict", "1")
    }
}

fun typeFilter() = TriStateFilter(
    "النوع",
    "type",
    "excludeType",
    listOf(
        "مانجا" to "Manga",
        "مانهوا" to "Manhwa",
        "مانها" to "Manhua",
        "رواية" to "Novel",
    ),
)

fun statusFilter() = CheckBoxFilter(
    "الحالة",
    "status",
    listOf(
        "مستمرة" to "Ongoing",
        "مكتملة" to "Completed",
        "متوقّفة مؤقتًا" to "Hiatus",
        "ملغاة" to "Cancelled",
    ),
)

fun ageRatingFilter() = CheckBoxFilter(
    "التصنيف العمري",
    "age",
    listOf(
        "للجميع" to "For all",
        "12+" to "12+",
        "13+" to "13+",
        "15+" to "15+",
        "16+" to "16+",
        "18+" to "18+",
        "21+" to "21+",
    ),
)

fun genreFilter() = TriStateFilter(
    "التصنيفات",
    "genre",
    "excludeGenre",
    listOf(
        "أكشن" to "Action",
        "للبالغين" to "Adult",
        "مغامرة" to "Adventure",
        "كوميديا" to "Comedy",
        "دوجينشي" to "Doujinshi",
        "دراما" to "Drama",
        "إتشي" to "Ecchi",
        "فانتازيا" to "Fantasy",
        "تبديل الجنس" to "Gender Bender",
        "حريم" to "Harem",
        "تاريخي" to "Historical",
        "رعب" to "Horror",
        "جوسي" to "Josei",
        "فنون قتالية" to "Martial Arts",
        "ناضج" to "Mature",
        "ميكا" to "Mecha",
        "غموض" to "Mystery",
        "نفسي" to "Psychological",
        "رومانسي" to "Romance",
        "حياة مدرسية" to "School Life",
        "خيال علمي" to "Sci-fi",
        "سينين" to "Seinen",
        "شوجو" to "Shoujo",
        "Shoujo Ai" to "Shoujo Ai",
        "شونين" to "Shounen",
        "Shounen Ai" to "Shounen Ai",
        "شريحة من الحياة" to "Slice of Life",
        "إثارة جنسية" to "Smut",
        "رياضة" to "Sports",
        "خارق للطبيعة" to "Supernatural",
        "مأساة" to "Tragedy",
        "ياوي" to "Yaoi",
    ),
)
