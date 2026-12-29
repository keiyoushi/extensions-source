package eu.kanade.tachiyomi.extension.ko.qtoon

import eu.kanade.tachiyomi.source.model.Filter

open class OptionFilter<T>(
    name: String,
    private val options: List<Pair<String, T>>,
    state: Int = 0,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray(), state) {
    val selected get() = options[state].second
}

class TypeFilter :
    OptionFilter<List<String>>(
        "종류",
        listOf(
            "전체" to listOf(WEBTOON, COMIC),
            "웹툰" to listOf(WEBTOON),
            "만화" to listOf(COMIC),
        ),
    )

class SortFilter(state: Int = 0) :
    OptionFilter<String>(
        "정렬",
        listOf(
            "인기순" to "C",
            "최신순" to "N",
            "무료 회차순" to "F",
        ),
        state,
    ) {
    companion object {
        const val LATEST = 1
    }
}

class GenreFilter :
    OptionFilter<String>(
        "장르",
        listOf(
            "전체" to "",
            "로맨스" to "1",
            "BL" to "2",
            "TL" to TL,
            "드라마" to "5",
            "판타지, 액션" to "7",
        ),
    ) {
    companion object {
        const val TL = "4"
    }
}
