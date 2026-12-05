package eu.kanade.tachiyomi.extension.ar.mangadar

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

open class SelectFilter(
    name: String,
    private val parameter: String,
    private val options: List<Pair<String, String>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    fun addTo(url: HttpUrl.Builder) {
        val value = options[state].second
        if (value.isNotEmpty()) url.addQueryParameter(parameter, value)
    }
}

class SortFilter :
    SelectFilter(
        "الترتيب",
        "sort",
        listOf(
            "الأحدث إضافة" to "new",
            "آخر التحديثات" to "updated",
            "الأكثر شعبية" to "popular",
            "الأعلى تقييماً" to "rating",
            "أبجدي" to "az",
        ),
    )

class TermFilter(name: String, parameter: String, terms: List<TermDto>) : SelectFilter(name, parameter, listOf("الكل" to "") + terms.map { it.name to it.id.toString() })
