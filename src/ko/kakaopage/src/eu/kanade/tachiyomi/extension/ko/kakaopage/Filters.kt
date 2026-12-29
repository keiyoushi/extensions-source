package eu.kanade.tachiyomi.extension.ko.kakaopage

import eu.kanade.tachiyomi.source.model.Filter

class ListOption(val name: String, val path: String, vararg val params: Pair<String, String>)

class ListFilter : Filter.Select<String>("목록", OPTIONS.map { it.name }.toTypedArray()) {
    val selected get() = OPTIONS[state]

    companion object {
        val POPULAR = ListOption("실시간 랭킹", "v1/landing/ranking", "ranking_type" to "hourly")
        val LATEST = ListOption("업데이트 순", "v1/landing/genre", "sort_opt" to "UPDATE")

        private val OPTIONS = listOf(
            POPULAR,
            ListOption("일간 랭킹", "v1/landing/ranking", "ranking_type" to "daily"),
            ListOption("주간 랭킹", "v1/landing/ranking", "ranking_type" to "weekly"),
            ListOption("월간 랭킹", "v1/landing/ranking", "ranking_type" to "monthly"),
            LATEST,
            ListOption("등록일 순", "v1/landing/genre", "sort_opt" to "PRODUCT_LATEST"),
            ListOption("오늘 UP", "v1/landing/today_up"),
            ListOption("연재무료", "v1/landing/freeseries", "tab_uid" to "0"),
            ListOption("신작", "v2/landing/dayofweek", "tab_uid" to "11", "bm" to "A"),
            ListOption("월", "v2/landing/dayofweek", "tab_uid" to "1", "bm" to "A"),
            ListOption("화", "v2/landing/dayofweek", "tab_uid" to "2", "bm" to "A"),
            ListOption("수", "v2/landing/dayofweek", "tab_uid" to "3", "bm" to "A"),
            ListOption("목", "v2/landing/dayofweek", "tab_uid" to "4", "bm" to "A"),
            ListOption("금", "v2/landing/dayofweek", "tab_uid" to "5", "bm" to "A"),
            ListOption("토", "v2/landing/dayofweek", "tab_uid" to "6", "bm" to "A"),
            ListOption("일", "v2/landing/dayofweek", "tab_uid" to "7", "bm" to "A"),
            ListOption("완결", "v2/landing/dayofweek", "tab_uid" to "12", "bm" to "A"),
        )
    }
}

class GenreFilter(private val genres: List<Pair<String, String>>) : Filter.Select<String>("장르 (연재무료 제외)", genres.map { it.first }.toTypedArray()) {
    val selected get() = genres[state].second
}

class SortFilter : Filter.Select<String>("검색 정렬", OPTIONS.map { it.first }.toTypedArray()) {
    val selected get() = OPTIONS[state].second

    companion object {
        private val OPTIONS = listOf("정확도 순" to "ACCURACY", "최신 순" to "LATEST")
    }
}

class CompletedFilter : Filter.CheckBox("완결만 보기 (검색)")
