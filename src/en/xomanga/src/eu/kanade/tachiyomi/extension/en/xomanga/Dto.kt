package eu.kanade.tachiyomi.extension.en.xomanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.toTrackers
import keiyoushi.utils.tryParse
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Instant

@Serializable
class IndexResponse(
    val latest: List<IndexEntry>,
)

@Serializable
class IndexEntry(
    private val title: String,
    private val image: String?,
    private val link: String,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = (baseUrl + link).toHttpUrl().queryParameter("id")!!,
        title = title,
        thumbnailUrl = image,
    )

    fun matchesQuery(query: String): Boolean = title.contains(query, ignoreCase = true)

    fun isExclusive(exclusiveTitles: List<String>): Boolean {
        val normalized = title.normalizeTitle()
        return exclusiveTitles.any { it in normalized }
    }
}

fun String.normalizeTitle(): String = lowercase().trim().replace(WHITESPACE_REGEX, " ")

private val WHITESPACE_REGEX = Regex("""\s+""")

@Serializable
class DetailsResponse(
    private val id: String,
    private val title: String,
    @SerialName("alternative_titles") private val altTitles: List<String> = emptyList(),
    private val description: String?,
    private val author: String?,
    private val artist: String?,
    private val cover: String?,
    private val tags: List<String> = emptyList(),
    private val demographic: List<String> = emptyList(),
    private val status: String?,
    private val type: String?,
    private val year: Int?,
    @SerialName("content_rating") private val contentRating: String?,
    @SerialName("original_language") private val originalLanguage: String?,
    private val trackers: List<String> = emptyList(),
    @SerialName("chapters_list") val chapters: List<ChapterEntry>,
) {
    fun toSManga() = SManga(
        url = id,
        title = title,
        altTitles = altTitles,
        thumbnailUrl = cover,
        author = author?.takeIf { it != "Unknown" },
        artist = artist?.takeIf { it != "Unknown" },
        description = MarkdownDescription.Builder().markdown(description).build(),
        genres = tags + demographic,
        status = when (status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        contentRating = when (contentRating) {
            "safe" -> SManga.ContentRating.Everyone
            "suggestive" -> SManga.ContentRating.Teen
            "erotica" -> SManga.ContentRating.Mature
            "pornographic" -> SManga.ContentRating.Adults
            else -> null
        },
        originalLanguage = originalLanguage ?: comicTypeLanguage(type),
        trackers = trackers.toTrackers(),
        externalLinks = trackers.mapNotNull { it.toHttpUrlOrNull() }.map { SManga.ExternalLink(it.host.removePrefix("www."), it.toString()) },
        extraInfo = listOf(SManga.ExtraInfo("Year", year?.toString())),
    )
}

@Serializable
class ChapterEntry(
    private val chapter: Double,
    private val link: String,
    private val date: String?,
    private val thumbnail: String?,
    @SerialName("is_vip") val vip: Boolean?,
) {
    fun toSChapter(baseUrl: String): SChapter {
        val url = (baseUrl + link).toHttpUrl()
        return SChapter(
            url = "${url.queryParameter("id")}#${url.queryParameter("ch")}",
            name = "Chapter ${chapter.toString().removeSuffix(".0")}",
            number = chapter,
            dateUpload = if (date != null && 'T' in date) Instant.tryParse(date) else DATE_FORMAT.tryParseDate(date),
            thumbnail = thumbnail?.let { SChapter.Thumbnail(it, aspectRatio = 0.7) },
            contentAccess = if (vip == true) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
        )
    }
}

private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)

@Serializable
class PageListResponse(
    val images: List<String>?,
    val protected: Boolean = false,
    @SerialName("is_vip") val vip: Boolean?,
)

@Serializable
class ProtectedChapterRequest(
    private val series: String,
    private val chapter: String,
    private val turnstile: String,
)

@Serializable
class ProtectedChapterResponse(
    val pages: List<String>,
)
