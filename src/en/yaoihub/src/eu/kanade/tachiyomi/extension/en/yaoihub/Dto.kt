package eu.kanade.tachiyomi.extension.en.yaoihub

import kotlinx.serialization.Serializable

@Serializable
class SeriesDto(
    val name: String,
    val alternateName: List<String> = emptyList(),
    val description: String?,
    val image: String?,
    val genre: List<String>,
)

// Props of the chapter list component, present with an empty list when a series has no chapters
@Serializable
class ChapterListDto(
    val mangaSlug: String,
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    val number: Double,
    val slug: String,
    val title: String?,
    val publishedAt: String,
)

@Serializable
class ReaderChapterDto(
    val images: List<ImageDto>,
)

@Serializable
class ImageDto(
    val url: String,
)
