package eu.kanade.tachiyomi.extension.ko.newtoon

import keiyoushi.source.model.SChapter
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class WebtoonsResponse(
    val html: String,
    val next: String?,
)

@Serializable
class EpisodesResponse(
    val items: List<EpisodeDto> = emptyList(),
    val next: String?,
)

@Serializable
class EpisodeDto(
    @SerialName("wr_id")
    private val id: Long,
    @SerialName("wr_subject")
    private val subject: String,
    @SerialName("wr_datetime")
    private val datetime: String?,
) {
    fun toSChapter() = SChapter(
        url = id.toString(),
        name = subject,
        number = EPISODE_NUMBER.find(subject)?.groupValues?.get(1)?.toDoubleOrNull() ?: Double.NaN,
        dateUpload = DATE_FORMAT.tryParseDateTime(datetime, SEOUL),
    )
}

private val EPISODE_NUMBER = Regex("""(\d+(?:\.\d+)?)화""")
private val SEOUL = ZoneId.of("Asia/Seoul")
private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
