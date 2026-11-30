package eu.kanade.tachiyomi.extension.es.kumanga

import eu.kanade.tachiyomi.source.model.SChapter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class OtherChapterDto(
    @SerialName("NumCap") private val number: String,
    private val title: String?,
) {
    fun toSChapter(mangaId: Int) = SChapter.create().apply {
        url = "/manga/$mangaId/capitulo/${this@OtherChapterDto.number}"
        name = buildString {
            append("Capítulo ", this@OtherChapterDto.number)
            if (!title.isNullOrBlank()) append(": ", title)
        }
    }
}

fun coverUrl(id: Int) = "https://static.kumanga.com/manga/${(id + 2499) / 2500}/$id.jpg"
