package eu.kanade.tachiyomi.extension.tr.okuscans

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

abstract class ParameterFilter(name: String, private val parameter: String, private val options: List<Pair<String, String>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {

    fun addTo(url: HttpUrl.Builder) {
        val value = options[state].second
        if (value.isNotEmpty()) url.addQueryParameter(parameter, value)
    }
}

class SortFilter :
    ParameterFilter(
        "Sıralama",
        "sort",
        listOf(
            "En Popüler" to "views",
            "Son Güncellenen" to "updated",
            "Yeni Eklenen" to "newest",
            "En Eski" to "oldest",
            "A-Z" to "alphabetical",
        ),
    )

class StatusFilter : ParameterFilter("Durum", "status", withAll("Devam Ediyor", "Tamamlandı", "Durduruldu"))

class TypeFilter : ParameterFilter("Tür", "type", withAll("Manhwa", "Manga", "Manhua"))

// The API only takes one genre
class GenreFilter :
    ParameterFilter(
        "Türler",
        "genre",
        withAll(
            "Aile",
            "Aksiyon",
            "Askeri",
            "Bilim Kurgu",
            "Büyü",
            "Doğa",
            "Doğaüstü",
            "Dövüş Sanatları",
            "Drama",
            "Ecchi",
            "Fantazi",
            "Finans - Ekonomi",
            "Geri Dönüş",
            "Gerilim",
            "Gizem",
            "Gündelik Yaşam",
            "Hafif çıplaklık",
            "Harem",
            "Hayatta Kalma",
            "Isekai",
            "Josei",
            "Kıyamet",
            "Komedi",
            "Korku",
            "Macera",
            "Murim",
            "Okul Hayatı",
            "Oyun",
            "Psikolojik",
            "Reenkarnasyon",
            "Romantizm",
            "Seinen",
            "Shoujo",
            "Shounen",
            "Sistem",
            "Spor",
            "Suç",
            "Süper Kahraman",
            "Tarihi",
            "Uzay",
            "Vampir",
            "Yayıncı",
            "Zamanda Yolculuk",
            "Zindan",
            "Zombi",
        ),
    )

private fun withAll(vararg values: String) = listOf("Tümü" to "") + values.map { it to it }
