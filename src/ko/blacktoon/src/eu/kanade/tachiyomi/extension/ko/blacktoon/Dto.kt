package eu.kanade.tachiyomi.extension.ko.blacktoon

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Serializable
class SeriesItem(
    @SerialName("x")
    val id: String,
    @SerialName("t")
    private val name: String,
    @SerialName("p")
    private val poster: String,
    @SerialName("au")
    private val author: String,
    @SerialName("g")
    val updatedAt: Long,
    @SerialName("tag")
    private val tagIds: String,
    @SerialName("c")
    private val platformId: String,
    @SerialName("pd")
    private val publishDayId: String,
    @SerialName("ag")
    private val age: String,
    @SerialName("co")
    private val countryId: String,
    @SerialName("h")
    val views: Long,
) {
    val tag get() = tagIds.split(",")
        .filter(String::isNotBlank)
        .map(String::toInt)

    val platform get() = platformId.toInt()

    val publishDay get() = publishDayId.toInt()

    var isCompleted = false

    fun matches(query: String): Boolean {
        val text = query.withoutSpaces()
        return name.withoutSpaces().contains(text, true) || author.withoutSpaces().contains(text, true)
    }

    fun toSManga(imageHost: HttpUrl) = SManga(
        url = id,
        title = name.trim(),
        thumbnailUrl = poster.takeIf { it.isNotEmpty() }?.let {
            imageHost.resolve(it.replace("_x4", "").replace("_x3", ""))!!.toString()
        },
        author = author.split(",").map(String::trim).filter(String::isNotEmpty).joinToString().ifEmpty { null },
        status = if (isCompleted) SManga.Status.COMPLETED else SManga.Status.ONGOING,
        originalLanguage = originalLanguagesMap[countryId.toInt()],
        contentRating = when {
            age == "19" || ADULT_TAG in tag -> SManga.ContentRating.Adults
            age != "0" -> SManga.ContentRating.Teen
            else -> null
        },
        genres = listOfNotNull(platformsMap[platform], publishDayMap[publishDay]) + tag.mapNotNull { tagsMap[it] },
        stats = SManga.Stats(views = views),
        readingMode = SManga.ReadingMode.LongStrip,
    )
}

@Serializable
class Chapter(
    private val id: String,
    @SerialName("t")
    private val title: String,
    @SerialName("d")
    private val date: String,
) {
    private val name get() = title.replace(FILE_NUMBER, "").trim()

    val number get() = EPISODE.find(name)?.groupValues?.get(1)?.toDouble()

    fun toSChapter(mangaId: String, number: Double) = SChapter(
        url = "$mangaId/$id",
        name = name,
        volume = VOLUME.find(name)?.groupValues?.get(1)?.toInt(),
        number = number,
        dateUpload = DateTimeFormatter.ISO_LOCAL_DATE.tryParseDate(date, ZoneId.of("Asia/Seoul")),
    )

    companion object {
        // "0031 - " before some names
        private val FILE_NUMBER = Regex("""^\d{4}\s*-\s*""")
        private val EPISODE = Regex("""(\d+(?:\.\d+)?)\s*화""")
        private val VOLUME = Regex("""(\d+)\s*권""")
    }
}

private const val ADULT_TAG = 16

private fun String.withoutSpaces() = filterNot { it.isWhitespace() }
