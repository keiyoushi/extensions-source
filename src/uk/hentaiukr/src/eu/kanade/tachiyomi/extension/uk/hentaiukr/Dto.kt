package eu.kanade.tachiyomi.extension.uk.hentaiukr

import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.ChronoField

private val DATE_FORMATTER = DateTimeFormatterBuilder()
    .appendPattern("yyyy-MM-dd HH:mm:ss")
    .optionalStart()
    .appendFraction(ChronoField.MICRO_OF_SECOND, 0, 6, true)
    .optionalEnd()
    .toFormatter()

@Serializable
class MangaList(
    private val manga: List<MangaData>,
    private val maliopys: List<MangaData>,
    private val korean: List<MangaData>,
) {
    fun toSManga(baseUrl: String): List<SManga> = listOf(
        "manga" to manga,
        "maliopys" to maliopys,
        "korean" to korean,
    ).flatMap { (category, list) ->
        list.map { it.toSMangaSingle(baseUrl, category) }
    }
}

@Serializable
class MangaData(
    private val name: String,
    @SerialName("eng_name") private val engName: String?,
    private val url: String,
    private val thumb: String,
    @SerialName("add_date") private val addDate: String,
    private val tags: List<MangaTags>,
) {
    fun toSMangaSingle(baseUrl: String, category: String): SManga = SManga(
        title = name.replace(" [Р18+]", ""),
        url = this@MangaData.url,
        thumbnailUrl = baseUrl.toHttpUrl().resolve(thumb).toString(),
        genres = tags.map { it.name },
        memo = buildJsonObject {
            put("date", DATE_FORMATTER.tryParseDateTime(addDate))
            put("type", category)
            put("eng", engName)
        },
    )
}

@Serializable
class MangaTags(
    val name: String,
)

@Serializable
class FilterElement(
    val name: String,
    val count: Int,
)
