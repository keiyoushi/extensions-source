package eu.kanade.tachiyomi.extension.ko.ddtoon

import eu.kanade.tachiyomi.multisrc.ddtoon.UriPartFilter

class SortFilter(popular: Boolean = false) : UriPartFilter("정렬", "odtype", listOf("최신순" to "", "인기순" to "hits"), if (popular) 1 else 0)

class DayFilter :
    UriPartFilter(
        "요일",
        "type2",
        listOf("전체" to "", "월" to "54", "화" to "55", "수" to "56", "목" to "57", "금" to "58", "토" to "59", "일" to "60", "10일" to "61"),
    )

class InitialFilter :
    UriPartFilter(
        "초성",
        "type3",
        listOf(
            "전체" to "", "ㄱ" to "1", "ㄴ" to "2", "ㄷ" to "3", "ㄹ" to "4", "ㅁ" to "5", "ㅂ" to "6", "ㅅ" to "7", "ㅇ" to "8",
            "ㅈ" to "9", "ㅊ" to "10", "ㅋ" to "11", "ㅌ" to "12", "ㅍ" to "13", "ㅎ" to "14", "A-Z" to "15", "0-9" to "16",
        ),
    )
