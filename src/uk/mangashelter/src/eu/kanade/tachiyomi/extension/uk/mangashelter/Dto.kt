package eu.kanade.tachiyomi.extension.uk.mangashelter

import keiyoushi.source.model.Page
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class PagesResponse(
    val items: List<PagesDto>,
    @SerialName("total_pages_count") val total: Int,
)

@Serializable
class PagesDto(
    private val image: String,
    @SerialName("page_number") private val number: Int,
) {
    fun toPage() = Page(index = number, imageUrl = image)
}

@Serializable
class FiltersDto(
    val genres: List<Pair<String, String>>,
    val authors: List<Pair<String, String>>,
    val translators: List<Pair<String, String>>,
)
