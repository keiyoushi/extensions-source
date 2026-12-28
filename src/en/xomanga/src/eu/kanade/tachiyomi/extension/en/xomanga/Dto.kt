package eu.kanade.tachiyomi.extension.en.xomanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.format.DateTimeFormatter
import kotlin.time.Instant

@Serializable
class IndexResponse(
    val latest: List<Manga>,
)

@Serializable
class Manga(
    private val title: String,
    private val image: String?,
    private val link: String,
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = (baseUrl + link).toHttpUrl().queryParameter("id").toString()
        title = this@Manga.title
        thumbnailUrl = image
    }

    fun matchesQuery(query: String): Boolean = query.isEmpty() || title.contains(query, ignoreCase = true)

    fun isExclusive(exclusiveTitles: Set<String>): Boolean {
        val normalised = title.lowercase().trim().replace(Regex("\\s+"), " ")
        return exclusiveTitles.any { normalised.contains(it) }
    }
}

@Serializable
class DetailsResponse(
    private val title: String,
    private val description: String?,
    private val cover: String?,
    private val tags: List<String>?,
    private val status: String?,
    @SerialName("chapters_list") val chaptersList: List<Chapters>,
) {
    fun toSManga() = SManga.create().apply {
        title = this@DetailsResponse.title
        description = this@DetailsResponse.description
        genres = tags.orEmpty()
        status = when (this@DetailsResponse.status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
        thumbnailUrl = cover
    }
}

@Serializable
class Chapters(
    private val chapter: Float,
    private val link: String,
    private val date: String?,
    @SerialName("is_vip") private val vip: Boolean? = false,
) {
    fun toSChapter(baseUrl: String, hideVip: Boolean): SChapter? {
        if (hideVip && vip == true) return null
        val prefix = if (vip == true) "\uD83D\uDD12 " else ""
        return SChapter.create().apply {
            val urlLink = (baseUrl + link).toHttpUrl()
            val slug = urlLink.queryParameter("id")
            val chapterNum = urlLink.queryParameter("ch")
            val chapterStr = if (chapter % 1f == 0f) chapter.toInt().toString() else chapter.toString()
            url = "$slug#$chapterNum"
            name = "${prefix}Chapter $chapterStr"
            dateUpload = if (date != null && 'T' in date) {
                Instant.tryParse(date)
            } else {
                dateFormat.tryParseDate(date)
            }
            chapterNumber = chapter
        }
    }
}

private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd")

@Serializable
class ImageResponse(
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
