package eu.kanade.tachiyomi.extension.vi.leesincomic

import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNames

@Serializable
class ComicsResponse(
    val comics: List<CatalogComicDto> = emptyList(),
)

@Serializable
class ComicResponse(
    val comic: ComicDto,
)

@Serializable
class ChapterResponse(
    val chapter: ChapterImagesDto,
)

// get_comics embeds every chapter, so skips those subtrees.
@Serializable
class CatalogComicDto(
    val id: String,
    val slug: String,
    val title: String,
    val status: String?,
    val genres: List<String> = emptyList(),
    val summary: String?,
    @SerialName("cover_image") val coverImage: String?,
    @SerialName("other_names") val otherNames: String?,
    val authors: List<String> = emptyList(),
    @SerialName("updated_at") val updatedAt: String?,
    val views: Long = 0,
    val likes: Long = 0,
    val rating: Double = 0.0,
) {
    val altTitles: List<String>
        get() = parseAltTitles(otherNames)
}

@Serializable
class ComicDto(
    val id: String,
    val slug: String,
    val title: String,
    val status: String?,
    val genres: List<String> = emptyList(),
    val summary: String?,
    @SerialName("cover_image") val coverImage: String?,
    @SerialName("banner_image") val bannerImage: String?,
    @SerialName("other_names") val otherNames: String?,
    val authors: List<String> = emptyList(),
    @SerialName("team_name") val teamName: String?,
    @SerialName("updated_at") val updatedAt: String?,
    val views: Long = 0,
    val likes: Long = 0,
    val follows: Long?,
    val rating: Double = 0.0,
    @SerialName("rating_count") val ratingCount: Int?,
    @SerialName("is_18_plus") val is18Plus: Int?,
    val chapters: List<ChapterDto> = emptyList(),
) {
    val altTitles: List<String>
        get() = parseAltTitles(otherNames)
}

private fun parseAltTitles(otherNames: String?): List<String> {
    if (otherNames == null || !otherNames.startsWith("[")) return emptyList()
    return otherNames.parseAs<JsonArray>().mapNotNull { it.stringOrNull }.filter { it.isNotBlank() }
}

@Serializable
class ChapterDto(
    val id: String,
    @JsonNames("chapter_number", "chapterNumber")
    val chapterNumber: Double?,
    val title: String?,
    @JsonNames("created_at", "createdAt")
    val createdAt: String?,
    @JsonNames("updated_at", "updatedAt")
    val updatedAt: String?,
    val views: Long?,
    @JsonNames("team_name", "teamName") val teamName: String?,
)

@Serializable
class ChapterImagesDto(
    val images: List<String> = emptyList(),
)
