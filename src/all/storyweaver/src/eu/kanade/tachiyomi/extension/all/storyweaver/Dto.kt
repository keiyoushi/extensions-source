package eu.kanade.tachiyomi.extension.all.storyweaver

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class SearchResponseDto(
    val ok: Boolean = false,
    val metadata: SearchMetadataDto?,
    val data: List<StorySummaryDto> = emptyList(),
)

@Serializable
class SearchMetadataDto(
    val page: Int = 1,
    val totalPages: Int = 1,
)

@Serializable
class StorySummaryDto(
    val id: Long = 0,
    val title: String = "",
    val slug: String = "",
    val language: String?,
    val level: String?,
    val description: String?,
    val coverImage: CoverImageDto?,
    val authors: List<PersonDto> = emptyList(),
    val illustrators: List<PersonDto> = emptyList(),
    val publisher: PublisherDto?,
    val isAudio: Boolean = false,
    val isGif: Boolean = false,
)

@Serializable
class StoryDetailResponseDto(
    val ok: Boolean = false,
    val data: StoryDetailDto?,
)

@Serializable
class StoryDetailDto(
    val id: Long = 0,
    val name: String = "",
    val slug: String = "",
    val language: String?,
    val level: String?,
    val description: String?,
    val copyrightNotice: String?,
    val publishedDate: String?,
    val readsCount: Long = 0,
    val likesCount: Long = 0,
    val coverImage: CoverImageDto?,
    val authors: List<PersonDto> = emptyList(),
    val illustrators: List<PersonDto> = emptyList(),
    val publisher: PublisherDto?,
    val awardsDetails: List<AwardDto>?,
    val isAudio: Boolean = false,
    val isGif: Boolean = false,
)

@Serializable
class TranslationsAndVideosResponseDto(
    val ok: Boolean = false,
    val data: TranslationsAndVideosDto?,
)

@Serializable
class TranslationsAndVideosDto(
    val categories: List<NamedQueryDto> = emptyList(),
    val tags: List<NamedQueryDto> = emptyList(),
)

@Serializable
class NamedQueryDto(
    val name: String = "",
)

@Serializable
class ReadResponseDto(
    val ok: Boolean = false,
    val data: ReadDataDto?,
)

@Serializable
class ReadDataDto(
    val orientation: String?,
    val language: String?,
    val isLanguageRtl: Boolean = false,
    val level: String?,
    val pages: List<ReadPageDto> = emptyList(),
)

@Serializable
class ReadPageDto(
    val pageId: Long = 0,
    @SerialName("pagePostion")
    val pagePosition: Int = 0,
    val pageType: String?,
    val coverImage: CoverImageDto?,
    val html: String?,
)

@Serializable
class CoverImageDto(
    val sizes: List<ImageSizeDto> = emptyList(),
) {
    fun bestUrl(): String? = sizes.maxByOrNull { it.width }?.url?.takeIf(String::isNotBlank)
}

@Serializable
class ImageSizeDto(
    val width: Double = 0.0,
    val url: String = "",
)

@Serializable
class PersonDto(
    val name: String = "",
)

@Serializable
class PublisherDto(
    val name: String = "",
)

@Serializable
class AwardDto(
    val description: String = "",
)

@Serializable
class FiltersResponseDto(
    val ok: Boolean = false,
    val data: FiltersDataDto?,
)

@Serializable
class FiltersDataDto(
    val language: FilterGroupDto?,
    val publisher: FilterGroupDto?,
    val category: FilterGroupDto?,
)

@Serializable
class FilterGroupDto(
    val queryValues: List<FilterValueDto> = emptyList(),
)

@Serializable
class FilterValueDto(
    val name: String = "",
    val queryValue: String = "",
)
