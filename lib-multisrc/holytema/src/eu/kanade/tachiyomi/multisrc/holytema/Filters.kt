package eu.kanade.tachiyomi.multisrc.holytema

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

class Option(name: String, val slug: String) : Filter.CheckBox(name)

open class OptionsFilter(name: String, options: List<Option>) : Filter.Group<Option>(name, options) {
    val checked get() = state.filter { it.state }.map { it.slug }
}

class TypeFilter : OptionsFilter("Seri Tipi", listOf(Option("Webtoon", "manhwa"), Option("Manga", "manga"), Option("Manhua", "manhua")))

class StatusFilter : OptionsFilter("Durum", listOf(Option("Devam Ediyor", "ongoing"), Option("Tamamlandı", "completed")))

class GenreFilter(genres: List<GenreDto>) : OptionsFilter("Türler", genres.map { Option(it.name, it.slug) })

class SortFilter : Filter.Select<String>("Sıralama", SORTS.map { it.first }.toTypedArray()) {
    val selected get() = SORTS[state].second
}

fun getFilters(genres: List<GenreDto>?) = FilterList(
    SortFilter(),
    TypeFilter(),
    StatusFilter(),
    genres?.let(::GenreFilter) ?: Filter.Header("Türleri yüklemek için 'Sıfırla'ya dokunun"),
)

private val SORTS = listOf(
    "Son Güncellenen" to "latest",
    "En Yeni Seri" to "newest",
    "Popüler · Haftalık" to "pop_week",
    "Popüler · Aylık" to "pop_month",
    "En Çok Okunan" to "pop_all",
    "En Yüksek Puan" to "rating",
    "A → Z" to "az",
    "Z → A" to "za",
)
