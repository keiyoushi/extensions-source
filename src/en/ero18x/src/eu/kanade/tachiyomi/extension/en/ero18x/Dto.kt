package eu.kanade.tachiyomi.extension.en.ero18x

import kotlinx.serialization.Serializable

@Serializable
class LiveSearchDto(
    val data: List<LiveSearchResult>,
)

// "No Manga found" replies carry an error entry without a url
@Serializable
class LiveSearchResult(
    val url: String?,
)
