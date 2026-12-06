package eu.kanade.tachiyomi.extension.zh.yemancomic

import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class SearchResponse(
    private val code: Int = 0,
    val data: List<SearchItem> = emptyList(),
)

@Serializable
class SearchItem(
    private val name: String,
    @SerialName("info_url") private val infoUrl: String,
) {
    fun toSManga(): SManga? {
        val id = mangaIdFromUrl(infoUrl) ?: return null
        if (name.isBlank()) return null
        return SManga.create().apply {
            url = id
            title = name
        }
    }
}
