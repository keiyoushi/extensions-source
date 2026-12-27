package eu.kanade.tachiyomi.extension.es.kumanga

import keiyoushi.source.model.SChapter
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

@OptIn(ExperimentalSerializationApi::class)
@Serializable
class OtherChapterDto(
    @SerialName("NumCap") @JsonNames("kxN") private val number: String,
    private val title: String?,
) {
    fun toSChapter(mangaId: Int) = SChapter(
        url = "/manga/$mangaId/capitulo/$number",
        name = buildString {
            append("Capítulo ", number)
            if (!title.isNullOrBlank()) append(": ", title)
        },
        number = number.toDoubleOrNull() ?: Double.NaN,
    )
}
