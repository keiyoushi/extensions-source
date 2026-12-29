package eu.kanade.tachiyomi.multisrc.uzaymanga

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

abstract class SelectFilter(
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
        "Sıralama",
        "sort",
        listOf(
            "En Yeni" to "new",
            "En Popüler" to "popular",
            "A-Z" to "name",
            "Son Güncelleme" to "update",
        ),
    )

class StatusFilter :
    SelectFilter(
        "Durum",
        "status",
        listOf(
            "Seçiniz..." to "",
            "Devam Ediyor" to "1",
            "Tamamlandı" to "2",
            "Durduruldu" to "3",
        ),
    )

class CountryFilter :
    SelectFilter(
        "Ülke",
        "country",
        listOf(
            "Seçiniz..." to "",
            "Japonya" to "3",
            "Güney Kore" to "2",
            "Çin" to "1",
            "Diğer" to "9",
        ),
    )

class CategoryFilter :
    SelectFilter(
        "Kategori",
        "category",
        listOf(
            "Seçiniz..." to "",
            "Aksiyon" to "aksiyon",
            "Avcı" to "avci",
            "Bebek" to "bebek",
            "Büyü" to "buyu",
            "Canavar" to "canavar",
            "Çete" to "cete",
            "Cin" to "cin",
            "Cin-serisi" to "cin-serisi",
            "Doğaüstü" to "dogaustu",
            "Doktor" to "doktor",
            "Dövüş" to "dovus",
            "Dövüş-sanatları" to "dovus-sanatlari",
            "Dram" to "dram",
            "Drama" to "drama",
            "Ecchi" to "ecchi",
            "Fantastik" to "fantastik",
            "Fantezi" to "fantezi",
            "Geçmişe-dönme" to "gecmise-donme",
            "Geri-dönüş" to "geri-donus",
            "Gizem" to "gizem",
            "Harem" to "harem",
            "Hayattan-kesitler" to "hayattan-kesitler",
            "Intikam" to "intikam",
            "Isekai" to "isekai",
            "Komedi" to "komedi",
            "Kule" to "kule",
            "Macera" to "macera",
            "Manhua" to "manhua",
            "Manhwa" to "manhwa",
            "Mature" to "mature",
            "Murim" to "murim",
            "Okul" to "okul",
            "Okul-hayatı" to "okul-hayati",
            "Oyun" to "oyun",
            "Peri" to "peri",
            "Reankarnasyon" to "reankarnasyon",
            "Reankarne" to "reankarne",
            "Romantik" to "romantik",
            "Romantizm" to "romantizm",
            "Sanal-gerçeklik" to "sanal-gerceklik",
            "Sci-fi" to "sci-fi",
            "Seinen" to "seinen",
            "Şeytani" to "seytani",
            "Shounen" to "shounen",
            "Şiddet" to "siddet",
            "Sistem" to "sistem",
            "Spor" to "spor",
            "Super-güç" to "super-guc",
            "Tarihi" to "tarihi",
            "Trajedi" to "trajedi",
            "Uzay Manga" to "uzay-manga",
            "Webtoon" to "webtoon",
            "Yetişkin" to "yetiskin",
            "Yıldız" to "yildiz",
            "Zindan" to "zindan",
            "Zindanlar" to "zindanlar",
            "Zorbalar" to "zorbalar",
        ),
    )
