package eu.kanade.tachiyomi.extension.vi.kirakira

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class ComicListDto(
    val comics: List<ComicDto> = emptyList(),
    @SerialName("current_page") private val currentPage: Int = 1,
    @SerialName("total_pages") private val totalPages: Int = 1,
) {
    fun toMangasPage(): MangasPage {
        val mangas = comics.mapNotNull { comic ->
            if (comic.type.equals("novel", ignoreCase = true)) return@mapNotNull null
            val slug = comic.id ?: return@mapNotNull null

            SManga(
                url = "/comics/$slug",
                title = comic.title,
                thumbnailUrl = comic.thumbnail?.ifBlank { null } ?: comic.bannerImageUrl?.ifBlank { null },
            )
        }

        return MangasPage(mangas, currentPage < totalPages)
    }
}

@Serializable
class ComicDto(
    val id: String?,
    val title: String,
    val thumbnail: String?,
    @SerialName("banner_image_url") val bannerImageUrl: String?,
    val type: String?,
)

@Serializable
class ComicDetailsDto(
    val title: String,
    val thumbnail: String?,
    @SerialName("banner_image_url") val bannerImageUrl: String?,
    val description: String?,
    val authors: String?,
    val status: String?,
    val type: String?,
    val genres: List<GenreDto> = emptyList(),
    @SerialName("other_names") val otherNames: List<String> = emptyList(),
    @SerialName("total_views") val totalViews: Long?,
    val followers: String?,
    val author: AuthorDto?,
    private val uploader: UploaderDto?,
    val chapters: List<ChapterDto> = emptyList(),
) {
    fun translatorNames(): List<String> = listOfNotNull(
        author?.name?.takeIf { it.isNotBlank() },
        uploader?.fullName?.takeIf { it.isNotBlank() },
    ).distinct()
}

@Serializable
class AuthorDto(
    val name: String?,
)

@Serializable
class UploaderDto(
    val fullName: String?,
)

@Serializable
class GenreListDto(
    val data: GenreListDataDto,
)

@Serializable
class GenreListDataDto(
    val genres: List<GenreDto> = emptyList(),
)

@Serializable
class GenreDto(
    val id: String?,
    val name: String?,
)

@Serializable
class ChapterDto(
    val id: Long?,
    val name: String?,
    val coinPrice: Int?,
    val unlockAt: String?,
    val views: Long?,
)

@Serializable
class ChapterPagesDto(
    val images: List<PageImageDto> = emptyList(),
    val coinPrice: Int?,
    val isPurchased: Boolean?,
)

@Serializable
class PageImageDto(
    val src: String?,
)

@Serializable
class ApiErrorDto(
    val message: String?,
)
