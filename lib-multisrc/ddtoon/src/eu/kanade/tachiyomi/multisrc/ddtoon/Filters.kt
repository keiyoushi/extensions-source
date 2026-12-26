package eu.kanade.tachiyomi.multisrc.ddtoon

import eu.kanade.tachiyomi.source.model.Filter

open class UriPartFilter(name: String, val param: String, private val options: List<Pair<String, String>>, state: Int = 0) : Filter.Select<String>(name, options.map { it.first }.toTypedArray(), state) {
    val value get() = options[state].second
}

class StatusFilter : UriPartFilter("상태", "sl", listOf("연재" to "", "완결" to "2"))

class GenreFilter :
    UriPartFilter(
        "장르",
        "type1",
        listOf(
            "전체" to "", "성인" to "6", "드라마" to "7", "판타지" to "8", "액션" to "9", "로맨스" to "10", "일상" to "11", "개그" to "12",
            "미스터리" to "13", "순정" to "14", "스포츠" to "15", "BL" to "16", "스릴러" to "17", "무협" to "18", "학원" to "19", "공포" to "20", "스토리" to "21",
        ),
    )
