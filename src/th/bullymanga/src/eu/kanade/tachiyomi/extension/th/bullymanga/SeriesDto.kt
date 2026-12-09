package eu.kanade.tachiyomi.extension.th.bullymanga

import kotlinx.serialization.Serializable

@Serializable
class SeriesDto(
    val name: String?,
    val image: String?,
    val description: String?,
)
