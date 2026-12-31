package eu.kanade.tachiyomi.extension.all.luscious

import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.languageTag
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class Input(
    private val display: String,
    private val page: Int,
    @SerialName("items_per_page")
    private val itemsPerPage: Int,
    private val filters: List<Facet>,
)

@Serializable
class Facet(
    private val name: String,
    private val value: String,
)

@Serializable
class AlbumList(
    val info: Info,
    val items: List<Album>,
)

@Serializable
class Info(
    @SerialName("has_next_page")
    val hasNextPage: Boolean,
)

@Serializable
class AlbumRelated(
    @SerialName("more_like_this")
    val moreLikeThis: List<Album>?,
    @SerialName("items_liked_like_this")
    val itemsLikedLikeThis: List<Album>?,
    @SerialName("items_created_by_this_user")
    val itemsCreatedByThisUser: List<Album>?,
)

@Serializable
class Album(
    private val url: String,
    private val title: String,
    private val cover: Cover,
) {
    fun toSManga() = SManga(url = url, title = title, thumbnailUrl = cover.url)
}

@Serializable
class FullAlbum(
    private val url: String,
    private val title: String,
    @SerialName("cover_variants")
    private val coverVariants: List<Cover>,
    private val description: String,
    @SerialName("is_manga")
    val isManga: Boolean,
    @SerialName("is_sfw")
    private val isSfw: Boolean,
    private val language: ItemWithTitle?,
    private val labels: List<String>,
    private val genres: List<ItemWithTitle>,
    private val audiences: List<ItemWithTitle>,
    private val tags: List<Tag>,
    @SerialName("number_of_pictures")
    val numberOfPictures: Int,
    @SerialName("number_of_animated_pictures")
    private val numberOfAnimatedPictures: Int,
    @SerialName("number_of_favorites")
    private val numberOfFavorites: Long,
    @SerialName("created_by")
    private val createdBy: User?,
    private val content: ItemWithTitle,
    private val created: Double,
    private val modified: Double,
) {
    val dateCreated get() = created.toMillis()
    val dateModified get() = modified.toMillis()

    // "Parody: my hero academia"
    private fun tagsOf(category: String) = tags.filter { it.category == category }.map { it.text.substringAfter(":").trim() }

    fun toSManga(isCut: Boolean, withLanguage: Boolean): SManga {
        val artists = tagsOf("Artist").joinToString().ifEmpty { null }
        return SManga(
            url = url,
            title = title,
            artist = artists,
            author = artists,
            description = MarkdownDescription.Builder()
                .description(if (isCut) "Log in via WebView to list all $numberOfPictures pictures" else null)
                .description(description)
                .build(),
            extraInfo = listOf(
                SManga.ExtraInfo("Parodies", tagsOf("Parody")),
                SManga.ExtraInfo("Characters", tagsOf("Character")),
                SManga.ExtraInfo("Pictures", numberOfPictures.toString()),
                SManga.ExtraInfo("Animated Pictures", numberOfAnimatedPictures.toString()),
                SManga.ExtraInfo("Uploader", createdBy?.displayName),
            ),
            genres = listOfNotNull(language?.title) +
                labels +
                genres.map { it.title } +
                audiences.map { it.title } +
                tags.map { it.text } +
                content.title,
            thumbnailUrl = coverVariants.largest()?.url,
            contentRating = if (isSfw) SManga.ContentRating.Everyone else SManga.ContentRating.Adults,
            stats = SManga.Stats(likes = numberOfFavorites),
            // "Japanese / 日本語"
            language = language?.title?.substringBefore(" / ")?.let(::languageTag)?.takeIf { withLanguage },
        )
    }
}

@Serializable
class ItemWithTitle(
    val title: String,
)

@Serializable
class Tag(
    val text: String,
    val category: String?,
)

@Serializable
class User(
    @SerialName("display_name")
    val displayName: String,
)

@Serializable
class Cover(
    val url: String,
    val height: Int,
    val width: Int,
)

fun List<Cover>.largest(): Cover? = maxByOrNull { it.height * it.width }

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
    val title: String,
    val url: String,
    private val created: Double,
    @SerialName("number_of_views")
    val numberOfViews: Long,
    @SerialName("number_of_favorites")
    val numberOfFavorites: Long,
    val thumbnails: List<Cover>,
    @SerialName("url_to_original")
    val urlToOriginal: String?,
    @SerialName("url_to_video")
    val urlToVideo: String?,
) {
    val dateUpload get() = created.toMillis()
}

private fun Double.toMillis() = toLong() * 1000L

@Serializable
class FilterData(
    val genres: List<FilterOption>,
    val languages: List<FilterOption>,
    val audiences: List<FilterOption>,
)

@Serializable
class FilterOption(
    val id: String,
    val title: String,
)

@Serializable
class ApiError(
    val error: String,
)
