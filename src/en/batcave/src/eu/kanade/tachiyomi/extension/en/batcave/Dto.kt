package eu.kanade.tachiyomi.extension.en.batcave

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class XFilters(
    @SerialName("filter_items") val filterItems: XFilterItems,
)

@Serializable
class XFilterItems(
    @SerialName("p") val publisher: XFilterItem,
    @SerialName("g") val genre: XFilterItem,
    @SerialName("adult") val ageRating: XFilterItem,
)

@Serializable
class XFilterItem(
    val values: List<FilterValue>,
)

@Serializable
class FilterValue(
    val id: Int,
    val value: String,
)

@Serializable
class Chapters(
    @SerialName("news_id") val comicId: Int,
    val chapters: List<Chapter>,
    val xhash: String = "",
)

@Serializable
class Chapter(
    val id: Int,
    @SerialName("posi") val number: Double,
    val title: String,
    val date: String,
)

@Serializable
class ReaderData(
    val images: List<String>,
    val placeholder: Boolean,
)

@Serializable
class RelatedComic(
    val name: String,
    val url: String,
    val thumbnail: String?,
)
