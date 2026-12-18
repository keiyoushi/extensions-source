package eu.kanade.tachiyomi.extension.ar.stellarsaber

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class SearchResponse(
    val data: SearchData,
)

@Serializable
class SearchData(
    val results: List<MangaDto>,
    @SerialName("max_pages") val maxPages: Int,
)

@Serializable
class MangaDto(
    val title: String,
    val url: String,
    val cover: String,
)

@Serializable
class CdnKeyResponse(
    val data: CdnKeyData,
)

@Serializable
class CdnKeyData(
    val key: String,
)
