package eu.kanade.tachiyomi.extension.ko.mootoon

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
            "랭킹순" to "K",
            "댓글순" to "T",
        ),
        state,
    ) {
    companion object {
        const val LATEST = 1
    }
}

// Both lists have their own genres
class GenreFilter :
    OptionFilter<Map<String, String>?>(
        "장르",
        listOf(
            "전체" to null,
            "무협" to mapOf(WEBTOON to "1", COMIC to "1"),
            "액션" to mapOf(WEBTOON to "2", COMIC to "2"),
            "판타지" to mapOf(WEBTOON to "8", COMIC to "8"),
            "드라마" to mapOf(WEBTOON to "4", COMIC to "4"),
            "로맨스" to mapOf(WEBTOON to "47", COMIC to "47"),
            "BL/GL" to mapOf(WEBTOON to "38", COMIC to "23"),
            "TL" to mapOf(COMIC to "55"),
            "스릴러" to mapOf(WEBTOON to "44", COMIC to "49"),
            "갬블" to mapOf(WEBTOON to "9", COMIC to "9"),
            "스포츠" to mapOf(WEBTOON to "3", COMIC to "3"),
            "기업" to mapOf(COMIC to "28"),
            "코믹" to mapOf(WEBTOON to "6", COMIC to "6"),
        ),
    )
