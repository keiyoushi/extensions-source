package eu.kanade.tachiyomi.extension.all.luscious

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class Info(
    @SerialName("has_next_page")
    val hasNextPage: Boolean,
)

// ALBUM LIST
@Serializable
class AlbumList(
    val info: Info,
    val items: List<Album>,
)

// ALBUM RELATED
@Serializable
class AlbumRelated(
    @SerialName("more_like_this")
    val moreLikeThis: List<Album>?,
    @SerialName("items_liked_like_this")
    val itemsLikedLikeThis: List<Album>?,
    @SerialName("items_created_by_this_user")
    val itemsCreatedByThisUser: List<Album>?,
)

// ALBUM
@Serializable
class Album(
    val url: String,
    val title: String,
    val cover: Cover,
)

@Serializable
class FullAlbum(
    val url: String,
    val title: String,
    val cover: Cover,
    val description: String,
    @SerialName("is_manga")
    val isManga: Boolean,
    val language: ItemWithTitle?,
    val labels: List<String>,
    val genres: List<ItemWithTitle>,
    val audiences: List<ItemWithTitle>,
    val tags: List<Tag>,
    @SerialName("number_of_pictures")
    val numberOfPictures: Int,
    @SerialName("number_of_animated_pictures")
    val numberOfAnimatedPictures: Int,
    val content: ItemWithTitle,
    val created: Double?,
    val modified: Double?,
)

@Serializable
class ItemWithTitle(
    val title: String,
)

@Serializable
class Tag(
    val text: String,
)

@Serializable
class Cover(
    val url: String,
    val height: Int,
    val width: Int,
)

// QUERY
@Serializable
class Input(
    val display: String,
    val page: Int,
    @SerialName("items_per_page")
    val itemsPerPage: Int,
    val filters: List<Filter>,
)

@Serializable
class Filter(
    val name: String,
    val value: String,
)

// PICTURES
@Serializable
class PictureList(
    val info: PictureListInfo,
    val items: List<Picture>,
)

@Serializable
class PictureListInfo(
    @SerialName("total_items")
    val totalItems: Int,
)

@Serializable
class Picture(
    val title: String?,
    val url: String?,
    val created: Double?,
    val thumbnails: List<Cover> = emptyList(),
    @SerialName("url_to_original")
    val urlToOriginal: String?,
    @SerialName("url_to_video")
    val urlToVideo: String?,
)

@Serializable
class ApiError(
    val error: String,
)
