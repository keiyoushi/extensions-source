package eu.kanade.tachiyomi.extension.vi.yurineko

import kotlinx.serialization.Serializable

@Serializable
class MangaListDto(
    val data: List<MangaDto>,
    val page: Int,
    val lastPage: Int,
)

@Serializable
class ChapterListDto(
    val data: List<ChapterDto>,
    val totalPages: Int?,
    val lastPage: Int?,
) {
    val pageCount: Int
        get() = totalPages ?: lastPage ?: 1
}

@Serializable
class MangaDto(
    val id: String,
    val title: String,
    val type: String,
    val thumbnailUrl: String?,
)

@Serializable
class MangaDetailsDto(
    val title: String,
    val description: String?,
    val thumbnailUrl: String?,
    val bgImage: String?,
    val status: String?,
    val type: String?,
    val isR18: Boolean?,
    val views: Long?,
    val favoritesCount: Long?,
    val averageRating: Double?,
    val ratingCount: Int?,
    val alternativeTitles: List<String>?,
    val group: GroupDto?,
    val tags: List<TagDto> = emptyList(),
    val linkedAuthors: List<LinkedPersonDto> = emptyList(),
    val linkedArtists: List<LinkedPersonDto> = emptyList(),
)

@Serializable
class GroupDto(
    val name: String,
)

@Serializable
class TagDto(
    val name: String,
)

@Serializable
class LinkedPersonDto(
    val name: String,
)

@Serializable
class ChapterDto(
    val id: String,
    val title: String?,
    val name: String?,
    val chapterNumber: String?,
    val order: Double?,
    val publishedAt: String?,
    val createdAt: String?,
    val views: Long?,
    val group: GroupDto?,
    val collabGroups: List<GroupDto>?,
)

@Serializable
class FilterData(
    val doujins: List<FilterOption>,
    val authors: List<FilterOption>,
    val artists: List<FilterOption>,
    val tags: List<FilterOption>,
    val groups: List<FilterOption>,
    val couples: List<FilterOption>,
)

@Serializable
class FilterOption(
    val name: String,
    val value: String,
)

@Serializable
class NamedCategoryItemDto(
    val id: String,
    val name: String,
)

@Serializable
class DoujinItemDto(
    val id: String,
    val name: String?,
    val title: String?,
) {
    val displayName: String
        get() = name ?: requireNotNull(title)
}

@Serializable
class SlugCategoryItemDto(
    val id: String,
    val name: String,
    val slug: String,
)

@Serializable
class CategoryMetaDto(
    val totalPages: Int,
)

@Serializable
class DoujinListDto(
    val data: List<DoujinItemDto>,
    val lastPage: Int?,
    val meta: CategoryMetaDto?,
) {
    val pageCount: Int
        get() = meta?.totalPages ?: lastPage ?: 1
}

@Serializable
class SlugCategoryListDto(
    val data: List<SlugCategoryItemDto>,
    val lastPage: Int,
) {
    val pageCount: Int
        get() = lastPage
}

@Serializable
class GroupListDto(
    val items: List<NamedCategoryItemDto>,
    val meta: CategoryMetaDto,
)
