package eu.kanade.tachiyomi.extension.ko.toptoon

import eu.kanade.tachiyomi.source.model.Filter

interface MangaFilter {
    fun matches(manga: MangaDto): Boolean
}

class SortFilter(index: Int = POPULAR) : Filter.Sort("정렬", OPTIONS.map { it.first }.toTypedArray(), Selection(index, false)) {
    val comparator: Comparator<MangaDto>
        get() {
            val (index, isAscending) = state!!
            val comparator = OPTIONS[index].second
            return if (isAscending) comparator else comparator.reversed()
        }

    companion object {
        private const val POPULAR = 0
        const val LATEST = 1

        private val OPTIONS = listOf<Pair<String, Comparator<MangaDto>>>(
            "주간 인기" to compareBy { it.meta.weeklyViewCount },
            "업데이트" to compareBy { it.lastUpdated.publishedAt },
            "신작" to compareBy { it.meta.openedAt },
            "조회수" to compareBy { it.meta.viewCount },
            "별점" to compareBy { it.meta.rating },
            "제목" to compareBy { it.meta.title },
        )
    }
}

class GenreFilter(genres: List<String>) :
    Filter.Select<String>("장르", arrayOf("전체", *genres.toTypedArray())),
    MangaFilter {
    override fun matches(manga: MangaDto) = state == 0 || values[state] in manga.genres
}

class StatusFilter :
    Filter.Select<String>("연재 상태", arrayOf("전체", "연재중", "완결")),
    MangaFilter {
    override fun matches(manga: MangaDto) = state == 0 || manga.isCompleted == (state == 2)
}

class DayFilter :
    Filter.Select<String>("연재 요일", arrayOf("전체", *DAYS)),
    MangaFilter {
    override fun matches(manga: MangaDto) = state == 0 || values[state] in manga.days
}
