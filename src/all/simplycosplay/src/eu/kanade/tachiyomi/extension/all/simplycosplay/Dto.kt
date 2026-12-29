package eu.kanade.tachiyomi.extension.all.simplycosplay

import kotlinx.serialization.Serializable

@Serializable
class ImageGallery(
    val description: String?,
    val image: List<String>,
    val author: Author?,
)

@Serializable
class Author(
    val name: String?,
)
