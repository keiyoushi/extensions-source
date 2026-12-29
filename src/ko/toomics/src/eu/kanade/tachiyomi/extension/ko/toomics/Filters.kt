package eu.kanade.tachiyomi.extension.ko.toomics

import eu.kanade.tachiyomi.source.model.Filter

open class OptionFilter(
    name: String,
    private val options: List<Pair<String, String>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selected get() = options[state].second
}

class ListFilter :
    OptionFilter(
        "목록",
        listOf(
            "인기" to "top100/type/famous",
            "신작 인기" to "top100/type/newest",
            "주간 인기" to "top100/type/weekly",
            "월간 인기" to "top100/type/monthly",
            "신작" to "toon_list/display/G2",
            "월요일" to "weekly/dow/1",
            "화요일" to "weekly/dow/2",
            "수요일" to "weekly/dow/3",
            "목요일" to "weekly/dow/4",
            "금요일" to "weekly/dow/5",
            "토요일" to "weekly/dow/6",
            "일요일" to "weekly/dow/7",
            "완결" to COMPLETED,
            "완결 (2코인)" to "finish/ord/2",
            "기다리면 무료" to "waitfree",
        ),
    ) {
    companion object {
        const val COMPLETED = "finish/ord/latest"
    }
}

class GenreFilter :
    OptionFilter(
        "장르",
        listOf(
            "전체" to "",
            "학원/액션" to "8",
            "판타지" to "1066",
            "드라마" to "5",
            "로맨스" to "1065",
            "개그" to "2570",
            "스포츠" to "1444",
            "무협/시대극" to "1443",
            "공포/스릴러" to "1441",
        ),
    )
