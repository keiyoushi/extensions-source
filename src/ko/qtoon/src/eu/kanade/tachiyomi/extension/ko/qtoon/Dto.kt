package eu.kanade.tachiyomi.extension.ko.qtoon

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class MangaListDto(
    @SerialName("title") val mangas: List<MangaDto>,
    @SerialName("remain") val hasNextPage: Boolean,
)

@Serializable
class MangaDto(
    @SerialName("tcode") private val id: String,
    @SerialName("tname") private val title: String,
) {
    fun toSManga() = SManga(
        url = id,
        title = title.trim(),
        thumbnailUrl = getCoverUrl(id),
    )
}

@Serializable
class ChapterListDto(
    @SerialName("s") private val rows: List<String>,
    @SerialName("is_prolog") private val prologue: String,
) {
    fun toSChapterList(mangaId: String, unit: String, isLoggedIn: Boolean): List<SChapter> {
        // id|price|rental price|access|adult|images|number|date|purchase|read|reader id|title
        val chapters = rows.map { it.split("|") }
        return chapters.map { chapter ->
            val number = chapter[6]
            val access = chapter[3]
            val isPurchased = chapter[8].isNotEmpty()
            // Such a prologue has no thumbnail, the site shows the next one
            val thumbnail = chapters.getOrNull(1)?.takeIf { prologue == "Y" && number == "0" } ?: chapter
            SChapter(
                url = chapter[10],
                name = listOfNotNull("$number$unit", chapter[11].ifEmpty { null }).joinToString(" - "),
                volume = if (unit == VOLUME) number.toInt() else null,
                number = if (unit == VOLUME) null else number.toDouble(),
                dateUpload = DATE_FORMAT.tryParseDate(chapter[7], ZoneId.of("Asia/Seoul")),
                thumbnail = SChapter.Thumbnail(getImageUrl(mangaId, "${thumbnail[0]}_ho_m"), 1.8),
                contentAccess = when {
                    isPurchased -> SChapter.ContentAccess.Unlocked
                    access == FREE || (access == FREE_FOR_MEMBERS && isLoggedIn) -> SChapter.ContentAccess.Open
                    else -> SChapter.ContentAccess.Locked
                },
                memo = buildJsonObject {
                    put("manga", mangaId)
                    put("isPaid", !isPurchased && access != FREE && access != FREE_FOR_MEMBERS)
                },
            )
        }.asReversed()
    }

    companion object {
        private const val VOLUME = "권"
        private const val FREE = "F"
        private const val FREE_FOR_MEMBERS = "J"
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.ROOT)
    }
}

@Serializable
class RelatedDto(
    @SerialName("s") private val series: List<String>?,
    @SerialName("r") private val recommended: List<String>?,
) {
    // type|id|genre|title|author|views|adult|unit|free chapters|
    fun toSMangaList() = (series.orEmpty() + recommended.orEmpty())
        .map { it.split("|") }
        .filterNot { it[0] == "소설" }
        .map { SManga(url = it[1], title = it[3], thumbnailUrl = getCoverUrl(it[1])) }
}

fun getImageUrl(mangaId: String, name: String) = "https://im.qtoon.co.kr/co/${mangaId.first()}/$mangaId/$name.jpg"

fun getCoverUrl(mangaId: String) = getImageUrl(mangaId, "${mangaId}_ve_b")

const val WEBTOON = "T"
const val COMIC = "D"
