package eu.kanade.tachiyomi.extension.all.mangatoon

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl

@Serializable
class DataDto<T>(val data: T?)

@Serializable
class DetailDto(
    private val title: String,
    private val description: String,
    private val announcement: String?,
    private val author: AuthorDto?,
    private val tags: List<TagDto> = emptyList(),
    @SerialName("is_end") private val isEnd: Boolean,
    @SerialName("is_mature") private val isMature: Boolean,
    @SerialName("image_url_without_superscript") private val imageUrl: String?,
    @SerialName("big_image_url") private val bigImageUrl: String?,
    private val score: Double?,
    @SerialName("score_count") private val scoreCount: Int,
    @SerialName("watch_count") private val watchCount: Long?,
    @SerialName("like_count") private val likeCount: Long?,
    @SerialName("favorite_count") private val favoriteCount: Long?,
    @SerialName("share_url") private val shareUrl: String,
) {
    // https://mangatoon.mobi/<lang>/<slug>?content_id=<id>&app_id=...
    val slug: String get() = shareUrl.toHttpUrl().pathSegments.last()

    fun toSManga(url: String) = SManga(
        url = url,
        title = title,
        thumbnailUrl = imageUrl?.toHttps(),
        banner = bigImageUrl?.toHttps(),
        author = author?.name?.trim()?.ifEmpty { null },
        status = if (isEnd) SManga.Status.COMPLETED else SManga.Status.ONGOING,
        contentRating = SManga.ContentRating.Mature.takeIf { isMature },
        // The score of a series without votes is 5
        rating = SManga.Rating.of(score, 5, scoreCount).takeIf { scoreCount > 0 },
        // The summary, then the publisher's notice
        description = MarkdownDescription.Builder()
            .description(description.removeSuffix(announcement.orEmpty()))
            .build(),
        genres = tags.map { it.name },
        stats = SManga.Stats(views = watchCount, likes = likeCount, followers = favoriteCount),
    )
}

@Serializable
class AuthorDto(val name: String)

@Serializable
class TagDto(val name: String)

@Serializable
class EpisodeDto(
    private val id: Long,
    private val title: String,
    private val weight: Double,
    @SerialName("open_at") private val openAt: Long,
    @SerialName("like_count") private val likeCount: Long?,
    @SerialName("is_fee") val isFee: Boolean,
) {
    fun toSChapter(urlLang: String, contentId: String) = SChapter(
        url = "/$urlLang/watch/$contentId/$id",
        name = title,
        number = weight,
        dateUpload = openAt * 1000,
        stats = SChapter.Stats(likes = likeCount),
    )
}

@Serializable
class PictureDto(private val url: String?) {
    // The site's reader loads the plain JPEG copy of each encrypted WebP file
    val imageUrl: String?
        get() = url?.replace("/encrypted/", "/watermark/")
            ?.replace(".webp", ".jpg")
            ?.replace(".e.pic.", "-e-pic.")
            ?.replace(".c.pic.", "-c-pic.")
            ?.toHttps()
}

private fun String.toHttps() = replace("http://", "https://")
