package eu.kanade.tachiyomi.extension.zh.kutoon

import eu.kanade.tachiyomi.extension.zh.kutoon.Kutoon.Companion.ZH_HANT
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl

@Serializable
class FilterData(
    val channel: SelectData,
    val tagName: String,
    val tags: List<SelectData>,
    val queries: List<QueryData>,
)

@Serializable
class SelectData(
    val name: String,
    val options: List<FilterOption>,
)

@Serializable
class QueryData(
    val param: String,
    val select: SelectData,
)

@Serializable
class FilterOption(
    val name: String,
    val value: String?,
)

@Serializable
class LinkedDataDto(
    val itemListElement: List<BreadcrumbItemDto>?,
    val aggregateRating: RatingDto?,
)

@Serializable
class BreadcrumbItemDto(
    val name: String,
    private val item: String?,
) {
    fun isChannel() = item?.toHttpUrl()?.pathSegments?.dropWhile { it == ZH_HANT }?.let { it.size == 2 && it[0] == "category" } == true
}

@Serializable
class RatingDto(
    val ratingValue: Double,
    val ratingCount: Int,
)
