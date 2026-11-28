package eu.kanade.tachiyomi.extension.en.dcuniverseinfinite

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
class SearchRequestDto(
    val page: Int,
    @SerialName("per_page") val perPage: Int,
    @SerialName("document_types") val documentTypes: List<String>,
    val q: String? = null,
    val filters: Map<String, Map<String, JsonElement>>,
    @SerialName("sort_field") val sortField: Map<String, String>,
    @SerialName("sort_direction") val sortDirection: Map<String, String>,
    @SerialName("apply_transform") val applyTransform: Boolean,
)

@Serializable
class DateRangeDto(
    val type: String,
    val from: String? = null,
    val to: String? = null,
)

@Serializable
class SearchResponseDto(
    private val records: Map<String, List<RecordDto>> = emptyMap(),
    private val info: Map<String, SearchInfoDto> = emptyMap(),
) {
    val items: List<RecordDto>
        get() = records.values.firstOrNull().orEmpty()

    val pageInfo: SearchInfoDto?
        get() = info.values.firstOrNull()
}

@Serializable
class SearchInfoDto(
    @SerialName("current_page") val currentPage: Int = 1,
    @SerialName("num_pages") val numPages: Int = 1,
)

@Serializable
class RecordDto(
    val uuid: String,
    val title: String? = null,
    val slug: String? = null,
    val description: String? = null,
    @SerialName("base_asset_url") val baseAssetUrl: String? = null,
)

@Serializable
class SeriesDto(
    val uuid: String,
    val title: String,
    val slug: String? = null,
    val description: String? = null,
    @SerialName("age_rating") val ageRating: String? = null,
    @SerialName("base_asset_url") val baseAssetUrl: String? = null,
    val tags: List<TagDto> = emptyList(),
    @SerialName("num_books") val numBooks: Map<String, Int> = emptyMap(),
)

@Serializable
class TagDto(
    val name: String,
    val categories: List<String> = emptyList(),
)

@Serializable
class SeriesBooksDto(
    @SerialName("num_pages") val numPages: Int = 1,
    val values: List<SeriesBookDto> = emptyList(),
)

@Serializable
class SeriesBookDto(
    val uuid: String,
    val slug: String? = null,
    val title: String? = null,
    @SerialName("issue_number") val issueNumber: String? = null,
    @SerialName("publish_date") val publishDate: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    val authors: List<CreatorDto> = emptyList(),
    val pencillers: List<CreatorDto> = emptyList(),
)

@Serializable
class CreatorDto(
    val name: String? = null,
)

@Serializable
class RightsDto(
    val rights: RightsInfoDto = RightsInfoDto(),
    @SerialName("user_guid") val userGuid: String? = null,
)

@Serializable
class RightsInfoDto(
    @SerialName("can_read") val canRead: Boolean = false,
    @SerialName("hd_available") val hdAvailable: Boolean = false,
)

@Serializable
class DownloadDto(
    val uuid: String,
    @SerialName("job_id") val jobId: String,
    val format: String,
    @SerialName("num_pages") val numPages: Int = 1,
    val images: List<DownloadImageDto> = emptyList(),
)

@Serializable
class DownloadImageDto(
    @SerialName("page_number") val pageNumber: Int,
    @SerialName("signed_url") val signedUrl: String? = null,
)

@Serializable
class BrowseSectionDto(
    val name: String,
    @SerialName("document_type") val documentType: String? = null,
    @SerialName("browse_filters") val browseFilters: List<BrowseFilterDto> = emptyList(),
)

@Serializable
class BrowseFilterDto(
    val name: String,
    val search: List<BrowseSearchDto> = emptyList(),
)

@Serializable
class BrowseSearchDto(
    @SerialName("filter_key") val filterKey: String,
    @SerialName("filter_value") val filterValue: String = "",
    @SerialName("filter_type") val filterType: String? = null,
)

/** Browse filters as cached by the filter fetching. */
@Serializable
class FilterSection(
    val name: String,
    val options: List<FilterOption>,
)

@Serializable
class FilterOption(
    val name: String,
    val key: String,
    val value: String,
)
