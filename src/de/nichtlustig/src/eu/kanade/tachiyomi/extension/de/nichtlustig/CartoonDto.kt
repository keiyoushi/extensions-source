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
    val dateUpload: Long get() = epochMillis(parseDate())

    fun matches(query: String): Boolean {
        val q = query.trim().lowercase()
        return title.lowercase().contains(q) || tags.lowercase().split(' ').any { it.isNotBlank() && it.contains(q) }
    }

    fun toSChapter(baseUrl: String, number: Int): SChapter {
        val d = parseDate()
        return SChapter(url = slug, name = title).apply {
            this.number = number.toDouble()
            dateUpload = epochMillis(d)
            thumbnail = SChapter.Thumbnail("$baseUrl/data/media/cartoons/thumbs/$image")
            memo = buildJsonObject {
                put("image", image)
                put("bonus_image", bonusImage)
            }
        }
    }

    /**
     * Slug-Format ist YYMMDD (z.B. "231205" = 5. Dezember 2023).
     * Manche Cartoons könnten davon abweichen; das Datum ist für die Sortierung
     * optional, daher werden ungültige Slugs bewusst zu null gemappt.
     */
    private fun parseDate(): LocalDate? {
        if (slug.length != 6 || !slug.all { it.isDigit() }) return null
        return try {
            LocalDate.of(2000 + slug.take(2).toInt(), slug.substring(2, 4).toInt(), slug.substring(4, 6).toInt())
        } catch (_: java.time.DateTimeException) {
            // Ungültiges Datum (z.B. Monat 13) – bewusst tolerieren, Sortierung fällt auf 0 zurück
            null
        }
    }
}

private fun epochMillis(date: LocalDate?): Long = date?.atStartOfDay(ZoneId.of("Europe/Berlin"))?.toInstant()?.toEpochMilli() ?: 0L
