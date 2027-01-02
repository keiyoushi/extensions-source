package eu.kanade.tachiyomi.extension.tr.sadscans

import eu.kanade.tachiyomi.source.model.Filter

class SortFilter :
    Filter.Sort(
        "Sırala",
        arrayOf("A-Z", "Okunma", "Puan"),
        Selection(0, true),
    ) {
    fun toValue(): String {
        val (index, ascending) = state ?: Selection(0, true)
        val value = arrayOf("name", "views", "rating")[index]
        // The site's own order is from A to Z, and from the highest number
        return if (ascending == (index == 0)) value else "-$value"
    }
}

class TypeFilter :
    Filter.Select<String>(
        "Tür",
        arrayOf("Tümü", "Manga", "Webtoon", "One Shot"),
    ) {
    fun toValue() = values[state].takeIf { state != 0 }
}

class StatusFilter :
    Filter.Select<String>(
        "Durumu",
        arrayOf("Tümü", "Devam Ediyor", "Tamamlandı", "Bırakıldı"),
    ) {
    fun toValue() = arrayOf(null, "devam-ediyor", "tamamlandi", "birakildi")[state]
}

class Genre(name: String, val id: Int) : Filter.CheckBox(name)

class GenreFilter :
    Filter.Group<Genre>(
        "Türler",
        listOf(
            Genre("Aksiyon", 2),
            Genre("Askeri", 21),
            Genre("Belirsizlik", 22),
            Genre("Bilim Kurgu", 32),
            Genre("Büyü", 17),
            Genre("Çeteler", 55),
            Genre("Doğaüstü", 42),
            Genre("Dövüş Sanatları", 18),
            Genre("Dram", 8),
            Genre("Fantastik", 10),
            Genre("Gerilim", 43),
            Genre("Gizem", 25),
            Genre("Günlük Yaşam", 38),
            Genre("Harem", 12),
            Genre("İblisler", 7),
            Genre("Komedi", 5),
            Genre("Korku", 14),
            Genre("Macera", 3),
            Genre("Ödül Kazanmış", 47),
            Genre("Okul", 31),
            Genre("Psikolojik", 28),
            Genre("Romantizm", 29),
            Genre("Seinen", 33),
            Genre("Shounen", 36),
            Genre("Spor", 40),
            Genre("Süper Güçler", 41),
            Genre("Tarihi", 13),
            Genre("Uzay", 39),
            Genre("Vampir", 44),
            Genre("Yetişkinler", 20),
            Genre("Yuri", 46),
        ),
    ) {
    fun toIds() = state.filter { it.state }.map { it.id }
}
