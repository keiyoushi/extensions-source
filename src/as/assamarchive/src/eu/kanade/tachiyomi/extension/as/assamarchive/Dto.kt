@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.`as`.assamarchive

import kotlinx.serialization.Serializable

@Serializable
class LoginRequestDto(
    val emailOrMobile: String,
    val password: String,
)

@Serializable
class BookSearchRequestDto(
    val searchText: String,
    val page: Int,
    val pageSize: Int,
    val book: String,
    val author: String,
    val genre: String,
)

@Serializable
class JournalSearchRequestDto(
    val searchText: String,
    val page: Int,
    val pageSize: Int,
    val journal: String,
    val year: String,
    val issue: String,
)

@Serializable
class XaasipatSearchRequestDto(
    val searchText: String,
    val page: Int,
    val pageSize: Int,
    val libraryName: String,
)

@Serializable
class CategorySearchRequestDto(
    val searchText: String,
    val page: Int,
    val pageSize: Int,
    val category: String,
)

@Serializable
class ArchiveSearchResponseDto(
    val data: List<ArchiveDocDto> = emptyList(),
    val recordsTotal: Int = 0,
)

@Serializable
class ArchiveDocDto(
    val id: Long,
    val docName: String,
    val authorName: String?,
    val genre: String?,
    val publishedYear: String?,
    val issueNumber: String?,
    val libraryName: String?,
    val description: String?,
    val category: String?,
    val uploadedPageCount: Int = 0,
)

@Serializable
class FilterEntryDto(
    val value: String,
    val isActive: Boolean = false,
)

@Serializable
class CachedFiltersDto(
    val books: List<String> = emptyList(),
    val authors: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val libraries: List<String> = emptyList(),
)
