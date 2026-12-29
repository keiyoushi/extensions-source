package eu.kanade.tachiyomi.extension.ko.mrblue

import eu.kanade.tachiyomi.source.model.Filter

open class OptionFilter(
    name: String,
    private val options: List<Pair<String, String?>>,
    state: Int = 0,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray(), state) {
    val selected get() = options[state].second
}

class TypeFilter :
    OptionFilter(
        "종류",
        listOf(
            "전체" to null,
            "웹툰" to WEBTOON,
            "만화" to COMIC,
        ),
    ) {
    companion object {
        const val WEBTOON = "WEBTOON"
        const val COMIC = "COMIC"
    }
}

class SortFilter(state: Int = 0) :
    OptionFilter(
        "정렬",
        listOf(
            "기본 (검색은 정확도순, 목록은 인기순)" to null,
            "인기순" to "RANK",
            "최신순" to "RECENT",
            "제목순" to "TITLE",
            "댓글수순" to "REVIEW",
        ),
        state,
    ) {
    companion object {
        const val LATEST = 2
    }
}

class StatusFilter :
    OptionFilter(
        "연재 상태",
        listOf(
            "전체" to null,
            "연재중" to "ONGOING",
            "완결" to "COMPLETED",
        ),
    )

class ReleaseFilter :
    OptionFilter(
        "신작",
        listOf(
            "전체" to null,
            "최근 1주" to "7",
            "최근 4주" to "28",
        ),
    )

class OptionBox(name: String, val value: String) : Filter.CheckBox(name)

open class OptionGroup(name: String, options: List<Pair<String, String>>) : Filter.Group<OptionBox>(name, options.map { (name, value) -> OptionBox(name, value) }) {
    val selected get() = state.filter { it.state }.joinToString(",") { it.value }
}

class GenreFilter(showAdult: Boolean) : OptionGroup("장르", if (showAdult) GENRES + ADULT_GENRES else GENRES)

class EventFilter :
    OptionGroup(
        "이벤트",
        listOf(
            "선물 무료쿠폰" to "GIFT",
            "기다리면 무료" to "WAIT_FOR_FREE",
            "추가 무료" to "FREE_VOLUME",
            "추가 할인" to "DISCOUNT",
            "캐시백" to "CASHBACK",
        ),
    )

private val GENRES = listOf(
    "로맨스 (웹툰)" to "21",
    "스릴러 (웹툰)" to "23",
    "GL (웹툰)" to "27",
    "BL" to "22",
    "드라마" to "07",
    "액션" to "24",
    "판타지" to "05",
    "무협 (만화)" to "04",
    "순정 (만화)" to "01",
    "스포츠 (만화)" to "09",
    "학원 (만화)" to "02",
    "할리퀸 (만화)" to "33",
)

private val ADULT_GENRES = listOf(
    "에로" to "12",
    "19로맨스 (만화)" to "15",
)
