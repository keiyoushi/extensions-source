package eu.kanade.tachiyomi.extension.ko.comictt

import eu.kanade.tachiyomi.multisrc.ddtoon.UriPartFilter

class SortFilter(popular: Boolean = false) : UriPartFilter("정렬", "odtype", listOf("최신순" to "", "인기순" to "hits", "신작순" to "ctime"), if (popular) 1 else 0)

class DayFilter :
    UriPartFilter(
        "요일",
        "type2",
        listOf("전체" to "", "월" to "54", "화" to "55", "수" to "56", "목" to "57", "금" to "58", "토일" to "5960"),
    )
