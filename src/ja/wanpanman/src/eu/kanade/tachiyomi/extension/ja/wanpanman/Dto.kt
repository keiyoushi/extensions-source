package eu.kanade.tachiyomi.extension.ja.wanpanman

import kotlinx.serialization.Serializable

@Serializable
class ImageSet(val imageItemList: List<ImageItem>)

@Serializable
class ImageItem(val fileName: String)
