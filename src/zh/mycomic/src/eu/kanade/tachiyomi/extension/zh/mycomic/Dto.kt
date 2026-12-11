package eu.kanade.tachiyomi.extension.zh.mycomic

import keiyoushi.source.model.SChapter
import kotlinx.serialization.Serializable

@Serializable
class Dto(
    private val id: Long,
    private val title: String,
) {
    fun toSChapter(dateUpload: Long, scanlator: String?) = SChapter.create().apply {
        name = title
        url = "/chapters/$id"
        this.dateUpload = dateUpload
        this.scanlators = listOfNotNull(scanlator)
    }
}
