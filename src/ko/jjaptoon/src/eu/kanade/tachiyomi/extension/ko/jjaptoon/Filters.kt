package eu.kanade.tachiyomi.extension.ko.jjaptoon

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

open class UriPartFilter(name: String, val param: String, private val options: List<Pair<String, String?>>, state: Int = 0) : Filter.Select<String>(name, options.map { it.first }.toTypedArray(), state) {
    val value get() = options[state].second
}

class SortFilter(popular: Boolean = false) : UriPartFilter("정렬", "sort", listOf("최신 업데이트" to "latest", "인기" to "popular", "신작" to "new", "즐겨찾기" to "favorite"), if (popular) 1 else 0)

class StatusFilter : UriPartFilter("상태", "pubSt", listOf("전체" to null, "연재 중" to "1", "휴재" to "2", "완결" to "3"))

class PlatformFilter :
    UriPartFilter(
        "플랫폼",
        "platform",
        listOf(
            "전체" to null, "Naver Webtoon" to "135", "Kakao" to "134", "Lezhin" to "136", "Toomics" to "137", "Bomtoon" to "138",
            "Toptoon" to "140", "Ridi" to "144", "Other" to "155",
        ),
    )

// The site lists some names twice, and shows the series of both
class CategoryFilter :
    UriPartFilter(
        "카테고리",
        "cat",
        listOf(
            "전체" to null, "월요일" to "101", "화요일" to "102", "수요일" to "103", "목요일" to "104", "금요일" to "105", "토요일" to "106",
            "일요일" to "107", "일반" to "108", "성인" to "157,127", "BL/백합" to "164,119", "12+" to "172", "15+" to "169", "19+" to "158",
            "액션" to "110", "일상" to "112", "로맨스" to "113", "소년" to "131", "개그/코미디" to "120", "개그" to "114", "학원" to "115",
            "SF" to "116", "SF/판타지" to "111", "스토리" to "117", "판타지" to "118,133", "연애/순정" to "121", "드라마" to "122",
            "시대극" to "123", "스포츠" to "124", "추리/미스터리" to "125", "공포/스릴러" to "126", "옴니버스" to "128", "에피소드" to "129",
            "무협" to "130", "기타" to "132",
        ),
    )

fun getFilters() = FilterList(
    Filter.Header("검색어 입력 시 필터는 무시됩니다"),
    SortFilter(popular = true),
    StatusFilter(),
    PlatformFilter(),
    CategoryFilter(),
)
