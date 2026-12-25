package eu.kanade.tachiyomi.extension.zh.ikmmh

import kotlinx.serialization.Serializable

@Serializable
class ChapterListDto(
    val length: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    val url: String,
    val name: String,
    val num: Double,
    val stime: String?,
)

@Serializable
class PicsDto(
    val data: PicsData,
)

@Serializable
class PicsData(
    val pic: List<PicDto>,
    val total: Int,
)

@Serializable
class PicDto(
    val pic: String,
)
