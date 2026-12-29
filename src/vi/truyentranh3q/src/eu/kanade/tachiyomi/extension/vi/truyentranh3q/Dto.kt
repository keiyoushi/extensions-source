package eu.kanade.tachiyomi.extension.vi.truyentranh3q

import keiyoushi.source.model.Page
import kotlinx.serialization.Serializable

@Serializable
class PagesDto(
    private val images: List<ImageDto>,
) {
    fun toPageList() = images.mapIndexed { index, image -> Page(index, imageUrl = image.link) }
}

@Serializable
class ImageDto(
    val link: String,
)
