package eu.kanade.tachiyomi.extension.de.nichtlustig

import keiyoushi.source.model.SChapter
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.format.DateTimeFormatter

@Serializable
class CartoonDto(
    val slug: String,
    val image: String,
    val title: String,
    @SerialName("bonus_image") val bonusImage: String = "",
    val tags: String = "",
    /** Cartoon highlighted by Joscha ("featured"), shown at the top of the website. */
    val featured: Boolean = false,
) {
    val dateUpload: Long get() = uploadDateMillis()

    fun matches(query: String): Boolean {
        val q = query.trim().lowercase()
        return title.lowercase().contains(q) || tags.lowercase().split(' ').any { it.isNotBlank() && it.contains(q) }
    }

    fun toSChapter(baseUrl: String, number: Int): SChapter = SChapter(url = slug, name = title).apply {
        this.number = number.toDouble()
        dateUpload = uploadDateMillis()
        thumbnail = SChapter.Thumbnail("$baseUrl/data/media/cartoons/thumbs/$image")
        memo = buildJsonObject {
            put("image", image)
            put("bonus_image", bonusImage)
        }
    }

    private fun uploadDateMillis(): Long = SLUG_DATE_FORMAT.tryParseDate(slug)
}

private val SLUG_DATE_FORMAT = DateTimeFormatter.ofPattern("yyMMdd")
