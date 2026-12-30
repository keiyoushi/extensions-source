package eu.kanade.tachiyomi.extension.ko.manakor

import eu.kanade.tachiyomi.source.model.Filter

open class ValueFilter(name: String, private val options: List<Pair<String, String?>>, state: Int = 0) : Filter.Select<String>(name, options.map { it.first }.toTypedArray(), state) {
    val value get() = options[state].second
}

open class QueryFilter(name: String, val param: String, options: List<Pair<String, String?>>, state: Int = 0) : ValueFilter(name, options, state)

class TypeFilter : ValueFilter("분류", listOf("일본만화" to null, "망가" to "manga", "BL만화" to "bl"))

class StatusFilter : QueryFilter("연재 상태 (일본만화만)", "status", listOf("전체" to null, "연재중" to "ongoing", "완결" to "completed"))

class SortFilter(state: Int = 0) : QueryFilter("정렬", "sort", listOf("업데이트" to null, "조회" to "views", "북마크" to "bookmarks"), state) {
    companion object {
        const val VIEWS = 1
    }
}

// The main genres have the lowest ids
class GenreFilter(genres: List<Genre>) : QueryFilter("장르", "genre", listOf("전체" to null) + genres.sortedBy { it.id }.map { it.name to it.id.toString() })

class RankingFilter : ValueFilter("랭킹", listOf("사용 안 함" to null, "일간" to "daily", "주간" to "weekly", "월간" to "monthly", "전체" to "all"))
