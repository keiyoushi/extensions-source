package eu.kanade.tachiyomi.extension.tr.sadscans

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.toMarkdown
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import kotlin.time.Instant

@Serializable
class LatestDto(
    private val data: List<LatestSeriesDto>,
    private val pagination: PaginationDto,
) {
    val hasNextPage get() = pagination.hasNextPage

    fun toSMangas(baseUrl: String) = data.map { it.toSManga(baseUrl) }
}

@Serializable
class PaginationDto(
    private val page: Int,
    val total: Int,
    val totalPages: Int,
) {
    val hasNextPage get() = page < totalPages
}

@Serializable
class LatestSeriesDto(
    @SerialName("series_name") private val name: String,
    @SerialName("series_sef") private val slug: String,
    private val chapters: List<LatestChapterDto>,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = seriesUrl(slug),
        title = name.unescape(),
        thumbnailUrl = baseUrl.resolve(chapters.firstOrNull()?.thumbnail),
    )
}

@Serializable
class LatestChapterDto(@SerialName("chap_thumb") val thumbnail: String?)

@Serializable
class SeriesDto(
    val id: String,
    private val name: String,
    @SerialName("alt_name") private val altNames: String?,
    @SerialName("sef") private val slug: String,
    private val type: String?,
    private val status: String?,
    private val author: String?,
    @SerialName("translation_group") val group: String?,
    private val thumb: String?,
    private val banner: String?,
    private val summary: String?,
    private val views: Long?,
    private val rating: RatingDto?,
    @SerialName("purchase_link") private val purchaseLink: String?,
    private val stats: SeriesStatsDto?,
) {
    fun toSManga(baseUrl: String, genres: List<GenreDto> = emptyList()) = SManga(
        url = seriesUrl(slug),
        title = name.unescape(),
        altTitles = altNames.orEmpty().unescape().split(',').map { it.trim() }.filter { it.isNotEmpty() },
        thumbnailUrl = baseUrl.resolve(thumb),
        banner = baseUrl.resolve(banner),
        author = author?.unescape(),
        status = when (status?.lowercase()) {
            "devam ediyor" -> SManga.Status.ONGOING
            "tamamlandı" -> SManga.Status.COMPLETED
            "bırakıldı" -> SManga.Status.DROPPED
            "durduruldu" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        rating = rating?.toRating(),
        description = summary?.let { Jsoup.parseBodyFragment(it, baseUrl).body().toMarkdown() },
        genres = genres.map { it.name },
        externalLinks = listOf(SManga.ExternalLink("Satın al", purchaseLink)),
        extraInfo = listOf(SManga.ExtraInfo("Tür", type)),
        stats = SManga.Stats(views = views, followers = stats?.reading),
        readingMode = when (type) {
            "Webtoon" -> SManga.ReadingMode.LongStrip
            else -> SManga.ReadingMode.RightToLeft
        },
    )
}

@Serializable
class RatingDto(private val average: Double, private val count: Int) {
    fun toRating() = if (count > 0) SManga.Rating.of(average, 5, count) else null
}

@Serializable
class SeriesStatsDto(val reading: Long?)

@Serializable
class GenreDto(val id: Int, val name: String)

@Serializable
class SeriesPageDto(
    val series: SeriesDto,
    private val chapters: List<ChapterDto>,
    val pagination: PaginationDto,
) {
    fun toSChapters(baseUrl: String) = chapters.map { it.toSChapter(baseUrl, series.group) }
}

@Serializable
class ChapterDto(
    @SerialName("chap_id") private val id: String,
    private val no: Double,
    private val name: String?,
    private val date: String?,
    private val views: Long?,
    private val thumb: String?,
    private val href: String,
) {
    fun toSChapter(baseUrl: String, group: String?) = SChapter(
        url = id,
        name = listOfNotNull(
            "${no.toString().removeSuffix(".0")}. Bölüm",
            name?.unescape()?.takeIf { it.isNotBlank() },
        ).joinToString(" - "),
        number = no,
        scanlators = listOfNotNull(group),
        dateUpload = Instant.tryParse(date),
        thumbnail = baseUrl.resolve(thumb)?.let { SChapter.Thumbnail(it) },
        stats = SChapter.Stats(views = views),
        memo = buildJsonObject { put("path", href) },
    )
}

// As older versions of the extension stored it
private fun seriesUrl(slug: String) = "/series/$slug"

private fun String.resolve(path: String?) = path?.let { toHttpUrl().resolve(it)?.toString() }

// The site's texts are stored as HTML
private fun String.unescape() = Parser.unescapeEntities(this, false).trim()
