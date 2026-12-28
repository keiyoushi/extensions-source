package eu.kanade.tachiyomi.extension.de.nichtlustig

import keiyoushi.source.model.SChapter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.ZoneId

@Serializable
class CartoonDto(
    val slug: String,
    val image: String,
    val title: String,
    @SerialName("bonus_image") val bonusImage: String = "",
    val tags: String = "",
    /** Von Joscha herausgehobener Cartoon ("featured"), der auf der Website ganz oben steht. */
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

    /**
     * Upload-Datum des Cartoons als Millisekunden seit der Epoche (Europe/Berlin).
     * Slug-Format ist YYMMDD (z.B. "231205" = 5. Dezember 2023); ungültige Slugs
     * liefern 0L, damit die Sortierung stabil bleibt, ohne abzuwerfen.
     */
    private fun uploadDateMillis(): Long {
        if (slug.length != 6 || !slug.all { it.isDigit() }) return 0L
        return try {
            LocalDate.of(2000 + slug.take(2).toInt(), slug.substring(2, 4).toInt(), slug.substring(4, 6).toInt())
                .atStartOfDay(ZoneId.of("Europe/Berlin"))
                .toInstant()
                .toEpochMilli()
        } catch (_: java.time.DateTimeException) {
            // Ungültiges Datum (z.B. Monat 13) – bewusst tolerieren, Sortierung fällt auf 0 zurück
            0L
        }
    }
}
