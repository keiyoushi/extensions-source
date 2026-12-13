package eu.kanade.tachiyomi.extension.en.luminaretranslations

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class ChapterDateDto(
    val id: Int,
    @SerialName("date_gmt") val dateGmt: String,
)

@Serializable
class FilterData(
    val genres: List<FilterOption>,
    val demographics: List<FilterOption>,
    val tags: List<FilterOption>,
    val statuses: List<FilterOption>,
    val authors: List<FilterOption>,
    val artists: List<FilterOption>,
)

@Serializable
class FilterOption(
    val name: String,
    val slug: String,
)
