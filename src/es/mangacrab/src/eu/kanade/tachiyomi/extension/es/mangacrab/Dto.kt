package eu.kanade.tachiyomi.extension.es.mangacrab

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jsoup.Jsoup
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class MangasDto(
    val items: List<MangaDto>,
    val pagination: PaginationDto,
)

@Serializable
class PaginationDto(
    @SerialName("has_next") val hasNext: Boolean,
)

@Serializable
class MangaDto(
    val id: Long,
    private val title: String,
    private val description: String?,
    private val cover: String?,
    private val permalink: String,
    private val status: StatusDto?,
    private val genres: List<GenreDto>,
) {
    fun toSManga() = SManga(
        url = getUrlWithoutDomain(permalink),
        title = title,
        thumbnailUrl = cover,
        description = MarkdownDescription.Builder()
            .description(description?.let { Jsoup.parseBodyFragment(it).body() }, keepNewlines = true)
            .build(),
        genres = genres.map { it.name },
        status = when (status?.raw) {
            "on-going", "en curso" -> SManga.Status.ONGOING
            "end", "finalizado" -> SManga.Status.COMPLETED
            "canceled" -> SManga.Status.CANCELLED
            "on-hold", "hiato" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        memo = buildJsonObject { put("mangaId", id) },
    )
}

@Serializable
class StatusDto(
    val raw: String,
)

@Serializable
class GenreDto(
    val name: String,
)

@Serializable
class ChaptersDto(
    val items: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    private val title: String,
    private val date: String,
    @SerialName("is_locked") val isLocked: Boolean,
    private val link: String,
) {
    fun toSChapter(mangaId: Long) = SChapter(
        url = getUrlWithoutDomain(link),
        name = if (isLocked) "🔒 $title" else title,
        dateUpload = DATE_FORMAT.tryParseDateTime(date, ZoneOffset.UTC),
        memo = buildJsonObject { put("mangaId", mangaId) },
    )
}

@Serializable
class ChapterContentDto(
    @SerialName("is_locked") val isLocked: Boolean,
    @SerialName("schedule_ts") val scheduleTs: Long,
    val security: SecurityDto?,
    val content: ContentDto?,
)

@Serializable
class SecurityDto(
    val enabled: Int,
    val header: String,
)

@Serializable
class ContentDto(
    val pages: List<String> = emptyList(),
    val images: List<String> = emptyList(),
    val text: String? = null,
)

@Serializable
class FiltersDto(
    val feeds: List<OptionDto>,
    val rankings: List<OptionDto>,
    val statuses: List<OptionDto>,
    val origins: List<OptionDto>,
    val genres: List<GenreOptionDto>,
)

@Serializable
class OptionDto(
    val value: String,
    val label: String,
)

@Serializable
class GenreOptionDto(
    val name: String,
    val slug: String,
)

@Serializable
class TokenDto(
    val token: String,
    @SerialName("expires_in") val expiresIn: Long,
)

private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
