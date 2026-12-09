package eu.kanade.tachiyomi.extension.tr.gafeland

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

fun getFilters() = FilterList(
    Filter.Header("Arama metni türü yok sayar"),
    GenreFilter(),
)

class GenreFilter : Filter.Select<String>("Tür", GENRES.map { it.first }.toTypedArray()) {
    val value get() = GENRES[state].second
}

private val GENRES = arrayOf(
    "Tüm Türler" to "",
    "Adaptasyon" to "adaptasyon",
    "Aksiyon" to "aksiyon",
    "Baba-kız serisi" to "baba-kiz-serisi",
    "BilimKurgu" to "bilimkurgu",
    "Büyü" to "buyu",
    "Çocukluk aşkı" to "cocukluk-aski",
    "Çok yakında" to "yakinda",
    "Doğaüstü" to "dogaustu",
    "Dövüş sanatları" to "dovus-sanatlari",
    "Dram" to "dram",
    "Drama" to "drama",
    "Fantastik" to "fantastik",
    "Fantezi" to "fantezi",
    "Gerilim" to "gerilim",
    "Gizem" to "gizem",
    "Hayatta kalma" to "hayatta-kalma",
    "Hayattan kesitler" to "hayattan-kesitler",
    "İsekai" to "isekai",
    "Komedi" to "komedi",
    "Comedy" to "comedy",
    "Macera" to "macera",
    "Modern" to "modern",
    "Murim" to "murim",
    "Okul hayatı" to "okul-hayati",
    "Oneshot" to "oneshot",
    "Psikolojik" to "psikolojik",
    "Reenkarnasyon" to "reenkarnasyon",
    "Reverse Harem" to "reverse-harem",
    "Romantik" to "romantik",
    "Romantizm" to "romantizm",
    "Sahte Evlilik" to "sahte-evlilik",
    "School Life" to "school-life",
    "Sci-fi" to "sci-fi",
    "Shoujo" to "shoujo",
    "Shouju" to "shouju",
    "Sistem" to "sistem",
    "Slice of Life" to "slice-of-life",
    "Tarihî" to "tarihi",
    "Ters Harem" to "ters-harem",
    "Trajedi" to "trajedi",
    "Webtoon" to "webtoon",
    "Zamanda Yolculuk" to "zamanda-yolculuk",
    "Zindan / Kule" to "zindan",
)
