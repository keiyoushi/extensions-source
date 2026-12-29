package eu.kanade.tachiyomi.extension.en.mycomic

import kotlinx.serialization.Serializable

@Serializable
class CatalogueResponseDto(
    val items: List<ComicSummaryDto>,
    val nextCursor: String?,
)

@Serializable
class ComicSummaryDto(
    val slug: String,
    val title: String,
    val coverImage: String?,
    val author: String?,
    val artist: String?,
    val status: String?,
    val views: Long?,
    val updatedAt: String?,
    val genres: List<ComicGenreWrapperDto>?,
)

@Serializable
class ComicDetailDto(
    val slug: String,
    val title: String,
    val synopsis: String?,
    val coverImage: String?,
    val author: String?,
    val artist: String?,
    val status: String?,
    val genres: List<ComicGenreWrapperDto>?,
    val chapters: List<ChapterDto>,
)

@Serializable
class ComicGenreWrapperDto(
    val genre: GenreNameDto,
)

@Serializable
class GenreNameDto(
    val name: String,
)

@Serializable
class ChapterDto(
    val id: String,
    val number: Double,
    val title: String?,
    val publishedAt: String?,
)

@Serializable
class PagesResponseDto(
    val items: List<PageItemDto>,
    val nextCursor: String?,
)

@Serializable
class PageItemDto(
    val pageNumber: Int,
    val imageUrl: String,
)
