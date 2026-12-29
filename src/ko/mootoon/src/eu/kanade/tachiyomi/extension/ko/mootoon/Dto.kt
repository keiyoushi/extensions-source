package eu.kanade.tachiyomi.extension.ko.mootoon

import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class MangaListDto(@SerialName("title") val mangas: List<MangaDto>)

@Serializable
class MangaDto(
    @SerialName("tcode") private val id: String,
    @SerialName("tname") private val title: String,
    // Given by the search
    val type: String?,
) {
    fun toSManga() = SManga(
        url = id,
        title = title.trim(),
        thumbnailUrl = getCoverUrl(id),
    )
}

fun getCoverUrl(id: String) = "https://im.mootoon.co.kr/co/${id.first()}/$id/${id}_ve_b.jpg"

const val WEBTOON = "T"
const val COMIC = "D"
