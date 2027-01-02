@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.`as`.duassamarchive

import kotlinx.serialization.Serializable

@Serializable
class FetchRecordsRequestDto(
    val searchText: String = "",
    val filterList: List<FilterInputDto> = emptyList(),
    val page: Int = 0,
)

@Serializable
class FilterInputDto(
    val filterName: String,
    val filterValue: String,
)

@Serializable
class FetchRecordsResponseDto(
    val data: List<ArchiveDocDto> = emptyList(),
    val recordsTotal: Int = 0,
    val recordsFiltered: Int = 0,
    val page: Int = 0,
    val pageSize: Int = 20,
)

@Serializable
class ArchiveDocDto(
    val id: Long,
    val docName: String,
    val language: String?,
    val writer: String?,
    val authorName: String?,
    val genre: String?,
    val material: String?,
    val script: String?,
)

@Serializable
class RawFilterGroupDto(
    val filterName: String,
    val filterValues: List<String> = emptyList(),
)

@Serializable
class CachedFiltersDto(
    val book: List<RawFilterGroupDto> = emptyList(),
    val manuscript: List<RawFilterGroupDto> = emptyList(),
)
