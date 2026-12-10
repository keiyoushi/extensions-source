package eu.kanade.tachiyomi.extension.all.danbooru

import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class Pool(
    val id: Int,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("post_ids") val postIds: List<Int>,
)

@Serializable
class Artist(
    private val id: Int,
    val name: String,
) {
    fun toSManga() = SManga(url = "/artists/$id", title = name.replace('_', ' '))
}

@Serializable
class Post(
    val id: Int,
    @SerialName("created_at") val createdAt: String?,
    @SerialName("file_url") val fileUrl: String?,
    @SerialName("media_asset") private val mediaAsset: MediaAsset?,
) {
    // Largest image the reader can show: the original, or a preview frame for videos and ugoira
    val imageUrl: String?
        get() = mediaAsset?.variants
            ?.filter { it.fileExt in IMAGE_EXTENSIONS }
            ?.maxWithOrNull(compareBy({ it.width }, { it.type == "original" }))
            ?.url
}

@Serializable
class MediaAsset(
    // Absent on posts hidden from anonymous users
    val variants: List<Variant> = emptyList(),
)

@Serializable
class Variant(
    val type: String,
    val url: String,
    val width: Int,
    @SerialName("file_ext") val fileExt: String,
)

private val IMAGE_EXTENSIONS = setOf("jpg", "png", "gif", "webp", "avif")
