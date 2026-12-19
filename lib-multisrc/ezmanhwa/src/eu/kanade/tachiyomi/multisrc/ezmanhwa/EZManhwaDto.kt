package eu.kanade.tachiyomi.multisrc.ezmanhwa

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.toMarkdown
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

internal val EZMANHWA_DATE_FORMAT by lazy {
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ENGLISH).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
}

internal val CHAPTER_PREFIX_REGEX = Regex("^(?i)(chapter|ch\\.?|episode|ep\\.?)\\s*.*")

@Serializable
data class EZManhwaSeriesListDto(
    val data: List<EZManhwaSeriesDto>,
    val totalPages: Int,
    @SerialName("current") val currentPage: Int,
)

// Used for both list (partial) and details (full) responses.
// Fields absent in the list response deserialize as null and are
// only populated after mangaDetailsParse sets initialized = true.
@Serializable
data class EZManhwaSeriesDto(
    val slug: String,
    val title: String,
    val cover: String? = null,
    val type: String? = null,
    val status: String? = null,
    val alternativeTitles: String? = null,
    val description: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val genres: List<EZManhwaGenreDto>? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@EZManhwaSeriesDto.title
        thumbnailUrl = cover
        author = this@EZManhwaSeriesDto.author?.trim()?.takeIf { it.isNotBlank() }
        artist = this@EZManhwaSeriesDto.artist?.trim()?.takeIf { it.isNotBlank() }
        description = this@EZManhwaSeriesDto.description?.let { Jsoup.parseBodyFragment(it).body().toMarkdown() }
        altTitles = listOfNotNull(alternativeTitles)
        genres = this@EZManhwaSeriesDto.genres?.map { it.name }.orEmpty()
        originalLanguage = when (type) {
            "MANGA" -> "ja"
            "MANHWA" -> "ko"
            "MANHUA" -> "zh"
            else -> null
        }
        status = when (this@EZManhwaSeriesDto.status) {
            "ONGOING", "MASS_RELEASED" -> SManga.Status.ONGOING
            "COMPLETED" -> SManga.Status.COMPLETED
            "DROPPED" -> SManga.Status.DROPPED
            "HIATUS" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
    }
}

@Serializable
data class EZManhwaGenreDto(val name: String)

@Serializable
data class EZManhwaChapterListDto(
    val data: List<EZManhwaChapterDto>,
    val totalPages: Int = 1,
    @SerialName("current") val currentPage: Int = 1,
)

@Serializable
data class EZManhwaChapterDto(
    val slug: String,
    val number: Double? = null,
    val title: String? = null,
    val cover: String? = null,
    val requiresPurchase: Boolean? = null,
    val createdAt: String? = null,
    val becameFreeAt: String? = null,
) {
    fun toSChapter(seriesSlug: String) = SChapter.create().apply {
        // Unified URL format: series/{seriesSlug}/chapters/{chapterSlug}
        // pageListRequest uses: $apiUrl/${chapter.url}
        // getChapterUrl uses:   $baseUrl/${chapter.url.replace("/chapters/", "/")}
        url = "series/$seriesSlug/chapters/$slug"
        val prefix = if (requiresPurchase == true) "\uD83D\uDD12 " else ""
        val numStr = this@EZManhwaChapterDto.number?.let {
            if (it % 1.0 == 0.0) it.toInt().toString() else it.toString()
        } ?: ""

        val parsedTitle = title?.trim()?.takeIf { it.isNotBlank() }

        val chapterName = if (numStr.isBlank()) {
            parsedTitle ?: "Chapter"
        } else {
            when {
                parsedTitle == null || parsedTitle == numStr -> "Chapter $numStr"
                isChapterTitle(parsedTitle, numStr) -> parsedTitle
                parsedTitle.startsWith("-") || parsedTitle.startsWith(":") -> "Chapter $numStr $parsedTitle"
                else -> "Chapter $numStr - $parsedTitle"
            }
        }

        name = prefix + chapterName
        chapterNumber = this@EZManhwaChapterDto.number?.toFloat() ?: -1f
        dateUpload = EZMANHWA_DATE_FORMAT.tryParse(becameFreeAt ?: createdAt)
        thumbnail = cover?.let { SChapter.Thumbnail(it) }
    }

    private fun isChapterTitle(title: String, numStr: String): Boolean = title.contains(numStr) && CHAPTER_PREFIX_REGEX.matches(title)
}

@Serializable
data class EZManhwaPageListDto(
    val images: List<EZManhwaImageDto>? = null,
    val requiresPurchase: Boolean? = null,
    val totalImages: Int? = null,
)

@Serializable
data class EZManhwaImageDto(val url: String)
