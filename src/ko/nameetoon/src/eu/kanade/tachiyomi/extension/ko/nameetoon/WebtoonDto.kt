package eu.kanade.tachiyomi.extension.ko.nameetoon

import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class WebtoonDto(
    @SerialName("wt_idx") val id: String,
    @SerialName("wt_title") private val title: String,
    @SerialName("wt_thumb") private val thumbnail: String?,
    @SerialName("wt_author") val author: String?,
    @SerialName("wt_company") val company: String?,
    @SerialName("wt_genre") val genre: String?,
    @SerialName("wt_fin") private val progress: String?,
) {
    val status get() = when (progress) {
        "연재중" -> SManga.Status.ONGOING
        "완결" -> SManga.Status.COMPLETED
        else -> SManga.Status.UNKNOWN
    }

    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = id
        title = this@WebtoonDto.title
        thumbnailUrl = thumbnail?.let { "$baseUrl/img/data/webtoon/$it" }
    }
}
