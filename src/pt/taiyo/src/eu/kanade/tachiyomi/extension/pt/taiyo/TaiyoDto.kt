package eu.kanade.tachiyomi.extension.pt.taiyo

import kotlinx.serialization.Serializable

@Serializable
class ApiResponseDto<T>(
    val data: T,
    val meta: PaginationMetaDto? = null,
)

@Serializable
class PaginationMetaDto(
    val page: Int = 1,
    val perPage: Int = 20,
    val total: Int = 0,
) {
    val hasNextPage: Boolean get() = page * perPage < total
}

@Serializable
class SearchRequestDto(
    val page: Int,
    val perPage: Int,
    val q: String? = null,
    val sort: List<SortOptionDto>? = null,
    val filter: SearchFilterDto,
)

@Serializable
class SortOptionDto(
    val field: String,
    val order: String,
)

@Serializable
class SearchFilterDto(
    val contentRating: FilterInDto,
    val type: FilterInDto? = null,
    val status: FilterInDto? = null,
    val demography: FilterInDto? = null,
)

@Serializable
class FilterInDto(
    val `in`: List<String>,
)

@Serializable
class SearchMediaDto(
    val id: String,
    val titles: List<String> = emptyList(),
    val mainTitle: MainTitleDto? = null,
    val coverUrl: String? = null,
)

@Serializable
class MainTitleDto(
    val title: String,
)

@Serializable
class MediaDetailsDto(
    val id: String,
    val synopsis: Map<String, String?>? = null,
    val status: String? = null,
    val tags: List<MediaTagDto> = emptyList(),
    val titles: List<MediaTitleDto> = emptyList(),
    val covers: List<MediaCoverDto> = emptyList(),
    val staffs: List<MediaStaffDto> = emptyList(),
)

@Serializable
class MediaTagDto(
    val key: String,
    val isSpoiler: Boolean = false,
)

@Serializable
class MediaTitleDto(
    val title: String,
    val language: String = "",
    val priority: Int = 0,
    val isMainTitle: Boolean = false,
)

@Serializable
class MediaCoverDto(
    val url: String,
    val isMainCover: Boolean = false,
)

@Serializable
class MediaStaffDto(
    val name: String,
    val role: String = "",
)

@Serializable
class ChapterDto(
    val id: String,
    val number: Double,
    val volume: String? = null,
    val title: String? = null,
    val language: String = "pt_br",
    val createdAt: String? = null,
    val isExternal: Boolean = false,
    val groups: List<ScanGroupDto> = emptyList(),
    val uploader: UploaderDto? = null,
)

@Serializable
class LatestChapterDto(
    val mediaId: String,
    val mediaTitle: String,
    val mediaCoverUrl: String? = null,
    val language: String = "pt_br",
)

@Serializable
class ScanGroupDto(
    val name: String,
)

@Serializable
class UploaderDto(
    val username: String? = null,
    val displayUsername: String? = null,
) {
    val bestName: String?
        get() = displayUsername?.takeIf { it.isNotBlank() }
            ?: username?.removePrefix(".")?.takeIf { it.isNotBlank() }
}

@Serializable
class ChapterDetailsDto(
    val pages: List<ChapterPageDto> = emptyList(),
)

@Serializable
class ChapterPageDto(
    val url: String,
)
