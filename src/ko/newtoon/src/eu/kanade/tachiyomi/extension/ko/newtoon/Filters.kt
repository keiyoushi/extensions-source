package eu.kanade.tachiyomi.extension.ko.newtoon

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

class StatusFilter : Filter.Select<String>("연재 상태", STATUS.map { it.second }.toTypedArray()) {
    val value get() = STATUS[state].first

    companion object {
        private val STATUS = listOf(
            "ongoing" to "연재중",
            "completed" to "완결",
        )
    }
}

class SortFilter : Filter.Select<String>("정렬", SORT.map { it.second }.toTypedArray()) {
    val value get() = SORT[state].first

    companion object {
        private val SORT = listOf(
            "latest" to "최신순",
            "popular" to "인기순",
        )
    }
}

class GenreFilter : Filter.Select<String>("장르", GENRES.map { it.second }.toTypedArray()) {
    val value get() = GENRES[state].first

    companion object {
        private val GENRES = listOf(
            "all" to "전체",
            "school" to "학원",
            "action" to "액션",
            "sf" to "SF",
            "story" to "스토리",
            "fantasy" to "판타지",
            "bl-yuri" to "BL/백합",
            "comedy" to "개그/코미디",
            "love" to "연애/순정",
            "drama" to "드라마",
            "romance" to "로맨스",
            "historical" to "시대극",
            "sports" to "스포츠",
            "daily" to "일상",
            "mystery" to "추리/미스터리",
            "horror" to "공포/스릴러",
            "adult" to "성인",
            "omnibus" to "옴니버스",
            "episode" to "에피소드",
            "martial" to "무협",
            "boy" to "소년",
            "other" to "기타",
        )
    }
}

class CompanyFilter : Filter.Select<String>("회사", COMPANIES.map { it.second }.toTypedArray()) {
    val value get() = COMPANIES[state].first

    companion object {
        private val COMPANIES = listOf(
            "all" to "전체",
            "naver" to "네이버",
            "daum" to "다음",
            "kakao" to "카카오",
            "lezhin" to "레진",
            "toomics" to "투믹스",
            "toptoon" to "탑툰",
            "comica" to "코미카",
            "battlecomics" to "배틀코믹",
            "comicgt" to "코믹GT",
            "ktoon" to "케이툰",
            "anytoon" to "애니툰",
        )
    }
}

class DayFilter : Filter.Select<String>("요일", DAYS.map { it.second }.toTypedArray()) {
    val value get() = DAYS[state].first

    companion object {
        private val DAYS = listOf(
            "all" to "전체",
            "1" to "월",
            "2" to "화",
            "3" to "수",
            "4" to "목",
            "5" to "금",
            "6" to "토",
            "7" to "일",
            "10" to "열흘",
        )
    }
}

fun getFilters() = FilterList(
    Filter.Header("검색어 입력 시 필터는 무시됩니다"),
    StatusFilter(),
    SortFilter(),
    GenreFilter(),
    CompanyFilter(),
    DayFilter(),
)
