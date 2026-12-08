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
    @SerialName("sort_field") val sortField: Map<String, String>? = null,
    @SerialName("sort_direction") val sortDirection: Map<String, String>? = null,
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
    private val records: Map<String, List<RecordDto>>,
    private val info: Map<String, SearchInfoDto>,
) {
    val items: List<RecordDto>
        get() = records.values.firstOrNull().orEmpty()

    val pageInfo: SearchInfoDto?
        get() = info.values.firstOrNull()
}

@Serializable
class SearchInfoDto(
    @SerialName("current_page") val currentPage: Int,
    @SerialName("num_pages") val numPages: Int,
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
    val tags: List<TagDto>? = null,
    @SerialName("num_books") val numBooks: Map<String, Int>,
)

@Serializable
class TagDto(
    val name: String? = null,
    val categories: List<String>? = null,
)

@Serializable
class SeriesBooksDto(
    @SerialName("num_pages") val numPages: Int,
    val values: List<SeriesBookDto>,
)

@Serializable
class SeriesBookDto(
    val uuid: String,
    val slug: String? = null,
    val title: String? = null,
    @SerialName("issue_number") val issueNumber: String? = null,
    @SerialName("print_release") val printRelease: String? = null,
    @SerialName("publish_date") val publishDate: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    val authors: List<CreatorDto>,
    val pencillers: List<CreatorDto>,
    @SerialName("exclusive_to_plans") val exclusiveToPlans: List<String>? = null,
    @SerialName("program_schedule") val programSchedule: List<ScheduleDto>? = null,
)

@Serializable
class BookDto(
    @SerialName("series_uuid") val seriesUuid: String,
)

@Serializable
class ClaimsDto(
    val data: ClaimsDataDto,
)

@Serializable
class ClaimsDataDto(
    @SerialName("urn:df:clm:premium") val premium: PremiumClaimDto,
)

@Serializable
class PremiumClaimDto(
    val plan: String? = null,
    @SerialName("user_type") val userType: String? = null,
)

@Serializable
class ScheduleDto(
    @SerialName("start_time") val startTime: String? = null,
    @SerialName("end_time") val endTime: String? = null,
    val type: List<String>,
    val plan: List<String>,
)

@Serializable
class CreatorDto(
    val name: String? = null,
)

@Serializable
class RightsDto(
    val rights: RightsInfoDto,
    @SerialName("user_guid") val userGuid: String? = null,
)

@Serializable
class RightsInfoDto(
    @SerialName("can_read") val canRead: Boolean,
    @SerialName("hd_available") val hdAvailable: Boolean? = null,
)

@Serializable
class DownloadDto(
    val uuid: String,
    @SerialName("job_id") val jobId: String,
    val format: String,
    @SerialName("num_pages") val numPages: Int,
    val images: List<DownloadImageDto>,
)

@Serializable
class DownloadImageDto(
    @SerialName("page_number") val pageNumber: Int,
    @SerialName("signed_url") val signedUrl: String? = null,
)

@Serializable
class BrowseResponseDto(
    @SerialName("collection_items") val collectionItems: List<BrowseCollectionItemDto>,
)

@Serializable
class BrowseCollectionItemDto(
    val item: BrowseItemDto,
)

@Serializable
class BrowseItemDto(
    val metadata: BrowseMetadataDto,
)

@Serializable
class BrowseMetadataDto(
    @SerialName("filter_sets") val filterSets: Map<String, BrowseFilterSetDto>,
)

@Serializable
class BrowseFilterSetDto(
    @SerialName("browse_filter_sections") val browseFilterSections: List<BrowseSectionDto>,
)

@Serializable
class BrowseSectionDto(
    val name: String,
    @SerialName("document_type") val documentType: String? = null,
    @SerialName("browse_filters") val browseFilters: List<BrowseFilterDto>,
)

@Serializable
class BrowseFilterDto(
    val name: String,
    val search: List<BrowseSearchDto>,
)

@Serializable
class BrowseSearchDto(
    @SerialName("filter_key") val filterKey: String,
    @SerialName("filter_value") val filterValue: String? = null,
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
