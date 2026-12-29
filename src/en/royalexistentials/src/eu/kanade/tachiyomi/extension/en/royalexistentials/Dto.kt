package eu.kanade.tachiyomi.extension.en.royalexistentials

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class TumblrApiResponseDto(
    @SerialName("posts-total")
    val postsTotal: Int,
    val posts: List<TumblrPostDto>,
)

@Serializable
class TumblrPostDto(
    val id: String,
    val type: String,
    val slug: String,
    @SerialName("unix-timestamp")
    val unixTimestamp: Long,
    @SerialName("photo-caption")
    val photoCaption: String?,
    @SerialName("photo-url-1280")
    val photoUrl1280: String?,
    @SerialName("photo-url-500")
    val photoUrl500: String?,
    @SerialName("photo-url-400")
    val photoUrl400: String?,
    @SerialName("photo-url-250")
    val photoUrl250: String?,
    val photos: List<TumblrPhotoDto>?,
) {
    fun bestPhotoUrl(): String? = photoUrl1280 ?: photoUrl500 ?: photoUrl400 ?: photoUrl250

    fun bestThumbnailUrl(): String? = photoUrl400 ?: photoUrl500 ?: photoUrl250 ?: photoUrl1280

    fun pageUrls(): List<String> {
        val setPhotos = photos
            ?.mapNotNull { it.bestPhotoUrl() }
            ?.takeIf { it.isNotEmpty() }
        if (setPhotos != null) return setPhotos
        return listOfNotNull(bestPhotoUrl())
    }
}

@Serializable
class TumblrPhotoDto(
    @SerialName("photo-url-1280")
    val photoUrl1280: String?,
    @SerialName("photo-url-500")
    val photoUrl500: String?,
    @SerialName("photo-url-400")
    val photoUrl400: String?,
    @SerialName("photo-url-250")
    val photoUrl250: String?,
) {
    fun bestPhotoUrl(): String? = photoUrl1280 ?: photoUrl500 ?: photoUrl400 ?: photoUrl250
}
