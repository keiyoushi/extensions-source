package eu.kanade.tachiyomi.extension.en.mangahot

import kotlinx.serialization.Serializable

@Serializable
class ChaptersDto(
    val html: String,
    val pages: Int,
)

@Serializable
class GenreDto(
    val name: String,
    val id: String,
)
