package eu.kanade.tachiyomi.extension.ko.anytoon

import eu.kanade.tachiyomi.source.model.Filter

class ListOption(val name: String, val path: String, vararg val params: Pair<String, String>)

class ListFilter : Filter.Select<String>("목록", OPTIONS.map { it.name }.toTypedArray()) {
    val selected get() = OPTIONS[state]

    companion object {
        val POPULAR = ListOption("실시간 랭킹", "top/list", "sort" to "realtime")
        val LATEST = ListOption("최신", "all/by-day", "sort" to "latest")

        private val OPTIONS = listOf(
            POPULAR,
            ListOption("주간 랭킹", "top/list", "sort" to "weekly"),
            ListOption("월간 랭킹", "top/list", "sort" to "monthly"),
            LATEST,
            ListOption("오리지널", "original/list", "sort" to "popular"),
            ListOption("만화 인기", "comics/list", "sort" to "hot"),
            ListOption("만화 최신", "comics/list", "sort" to "latest"),
            ListOption("신작", "all/series", "day" to "NEW"),
            ListOption("월", "all/series", "day" to "MON"),
            ListOption("화", "all/series", "day" to "TUE"),
            ListOption("수", "all/series", "day" to "WED"),
            ListOption("목", "all/series", "day" to "THU"),
            ListOption("금", "all/series", "day" to "FRI"),
            ListOption("토", "all/series", "day" to "SAT"),
            ListOption("일", "all/series", "day" to "SUN"),
        )
    }
}

class GenreFilter : Filter.Select<String>("장르 (신작, 요일 제외)", OPTIONS.map { it.first }.toTypedArray()) {
    val selected get() = OPTIONS[state].second

    companion object {
        private val OPTIONS = listOf(
            "전체" to "ALL",
            "로맨스" to "ROMANCE",
            "로판" to "ROFAN",
            "BL" to "BL",
            "드라마" to "DRAMA",
            "남성" to "MEN",
            "판타지" to "FANTASY",
            "스릴러" to "THRILLER",
        )
    }
}

class CompletedFilter : Filter.CheckBox("완결만 보기 (랭킹, 최신)")
