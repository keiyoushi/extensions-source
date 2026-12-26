package eu.kanade.tachiyomi.extension.fr.yureiscan

import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class SearchResultDto(
    private val id: Int,
    private val title: String,
    @SerialName("cover_image") private val coverImage: String?,
) {
    fun toSManga() = SManga(url = "/manga.php?id=$id", title = title, thumbnailUrl = coverImage)
}
