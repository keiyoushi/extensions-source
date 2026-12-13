package eu.kanade.tachiyomi.extension.all.myreadingmanga

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class Term(val name: String, val slug: String)

@Serializable
class FilterData(
    val genres: List<Pair<String, String>>,
    val tags: List<Pair<String, String>>,
    val categories: List<Pair<String, String>>,
    val pairings: List<Pair<String, String>>,
    val groups: List<Pair<String, String>>,
)

@Serializable
class LangTerm(val id: Int)

@Serializable
class PopularPost(
    val link: String,
    val title: Rendered,
    @SerialName("class_list") val classList: List<String>,
    @SerialName("_embedded") val embedded: Embedded?,
)

@Serializable
class Rendered(val rendered: String)

@Serializable
class Embedded(
    @SerialName("wp:featuredmedia") val featuredMedia: List<FeaturedMedia>?,
)

@Serializable
class FeaturedMedia(@SerialName("source_url") val sourceUrl: String?)
