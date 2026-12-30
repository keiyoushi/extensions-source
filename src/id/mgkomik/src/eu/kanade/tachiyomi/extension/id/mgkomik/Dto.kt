package eu.kanade.tachiyomi.extension.id.mgkomik

import kotlinx.serialization.Serializable

@Serializable
class BrowseDto(
    val html: String,
    val page: Int,
    val pages: Int,
)

@Serializable
class FilterData(
    val genres: List<Pair<String, String>>,
    val years: List<String>,
)
