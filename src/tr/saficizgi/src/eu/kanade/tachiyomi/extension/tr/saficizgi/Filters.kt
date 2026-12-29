package eu.kanade.tachiyomi.extension.tr.saficizgi

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

interface ConditionFilter {
    val conditions: List<String>
}

class SortFilter : Filter.Sort("Sıralama", SORTS.map { it.first }.toTypedArray(), Selection(0, ascending = false)) {
    val value get() = state!!.let { (if (it.ascending) "" else "-") + SORTS[it.index].second }

    companion object {
        private val SORTS = listOf(
            "Popülerlik" to "metadata.popularity",
            "Son Güncelleme" to "updated",
            "Alfabetik" to "title_turkish",
            "Puanlama" to "metadata.averageScore",
            "Yeni Eklenenler" to "created",
        )
    }
}

open class SelectFilter(name: String, private val options: List<Pair<String, String?>>) :
    Filter.Select<String>(name, options.map { it.first }.toTypedArray()),
    ConditionFilter {
    override val conditions get() = listOfNotNull(options[state].second)
}

class TranslationFilter : SelectFilter("Çeviri Türü", listOf("Hepsi" to null, "İnsan" to "is_machine = false", "Makine" to "is_machine = true"))

class FormatFilter :
    SelectFilter(
        "Format",
        listOf("Hepsi" to null, "Manga" to "type = \"MANGA\"", "Manhwa" to "type = \"MANHWA\"", "Manhua" to "type = \"MANHUA\"", "Tek Bölüm" to "type = \"ONE_SHOT\""),
    )

class StatusFilter :
    SelectFilter(
        "Durum",
        listOf(
            "Hepsi" to null,
            "Devam Ediyor" to "status = \"RELEASING\"",
            "Tamamlandı" to "status = \"FINISHED\"",
            "Ara Verildi" to "status = \"HIATUS\"",
            "İptal Edildi" to "status = \"CANCELLED\"",
        ),
    )

class Genre(name: String) : Filter.CheckBox(name)

class GenreFilter(genres: List<String>) :
    Filter.Group<Genre>("Türler", genres.map(::Genre)),
    ConditionFilter {
    override val conditions get() = state.filter { it.state }.map { "genres ~ \"${it.name}\"" }
}

fun getFilters(genres: List<String>) = FilterList(
    listOfNotNull(
        SortFilter(),
        TranslationFilter(),
        FormatFilter(),
        StatusFilter(),
        GenreFilter(genres).takeIf { genres.isNotEmpty() },
    ),
)
