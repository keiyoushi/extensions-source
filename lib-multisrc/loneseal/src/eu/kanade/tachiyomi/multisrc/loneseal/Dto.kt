package eu.kanade.tachiyomi.multisrc.loneseal

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import kotlin.time.Instant

@Serializable
class SearchResponseDto(
    val data: List<MangaDto>,
    private val limit: Int,
    private val total: Int,
) {
    fun toMangasPage(page: Int, mangaUrlPrefix: String, apiUrl: String) = MangasPage(
        data.map { it.toSManga(mangaUrlPrefix, apiUrl) },
        page * limit < total,
    )
}

@Serializable
class MangaDto(
    private val title: String,
    val slug: String,
    @SerialName("poster_image_url") private val posterImageUrl: String?,
) {
    fun toSManga(mangaUrlPrefix: String, apiUrl: String) = SManga(
        url = "$mangaUrlPrefix$slug",
        title = title.trim(),
        thumbnailUrl = posterImageUrl?.toImageUrl(apiUrl),
    )
}

@Serializable
class GenreDto(
    val name: String,
    val slug: String,
)

@Serializable
class SeriesDetailDto(
    private val title: String,
    val slug: String,
    val synopsis: String?,
    @SerialName("poster_image_url") private val posterImageUrl: String?,
    @SerialName("comic_status") private val comicStatus: String?,
    @SerialName("author_name") private val authorName: String?,
    @SerialName("artist_name") private val artistName: String?,
    @SerialName("primary_genre") private val primaryGenre: String?,
    @SerialName("comic_subtype") private val comicSubtype: String?,
    @SerialName("alternative_titles") private val alternativeTitles: JsonElement?,
    @SerialName("rating_average") private val ratingAverage: Double?,
    @SerialName("rating_count") private val ratingCount: Int?,
    @SerialName("age_rating") private val ageRating: String?,
    @SerialName("release_year") private val releaseYear: Int?,
    @SerialName("publisher_name") private val publisherName: String?,
    val genres: List<GenreDto>,
    val units: List<ChapterDto>,
) {
    fun toSManga(mangaUrlPrefix: String, apiUrl: String) = SManga(
        url = "$mangaUrlPrefix$slug",
        title = title.trim(),
        thumbnailUrl = posterImageUrl?.toImageUrl(apiUrl),
        author = authorName,
        artist = artistName,
        description = MarkdownDescription.Builder()
            .info(comicSubtype?.lowercase()?.replaceFirstChar { it.uppercase() }, ageRating, releaseYear?.toString())
            .separator()
            .description(synopsis?.let { Jsoup.parseBodyFragment(it).body() }, keepNewlines = true)
            .build(),
        rating = SManga.Rating.of(ratingAverage?.takeIf { it > 0 && (ratingCount ?: 0) > 0 }, max = 10, votes = ratingCount),
        altTitles = alternativeTitles.toTitles(),
        extraInfo = listOf(SManga.ExtraInfo("Publisher", publisherName)),
        genres = buildList {
            if (primaryGenre != null) add(primaryGenre)
            addAll(genres.map { it.name })
        }.distinct(),
        originalLanguage = when (comicSubtype?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        },
        status = comicStatus.parseStatus(),
    )
}

@Serializable
class ChapterDto(
    private val slug: String,
    private val number: Float,
    private val title: String?,
    @SerialName("created_at") private val createdAt: String?,
    @SerialName("is_locked") private val isLocked: Boolean = false,
) {
    fun toSChapter(seriesSlug: String, includeChapterTitle: Boolean) = SChapter(
        url = "/comic/$seriesSlug/chapter/$slug",
        name = buildString {
            if (isLocked) append("🔒 ")
            append("Chapter ${number.toString().removeSuffix(".0")}")
            if (includeChapterTitle && title != null && !bareChapterLabelRegex.matches(title)) append(" - $title")
        },
        chapterNumber = number,
        dateUpload = Instant.tryParse(createdAt),
    )
}

@Serializable
class ChapterPagesResponseDto(
    val chapter: ChapterPagesDto = ChapterPagesDto(),
)

@Serializable
class ChapterPagesDto(
    // Some sites send true/false, others 0/1
    @SerialName("is_scrambled") private val scrambled: JsonPrimitive? = null,
    val pages: List<PageDto> = emptyList(),
) {
    val isScrambled get() = scrambled?.booleanOrNull ?: (scrambled?.intOrNull == 1)
}

@Serializable
class PageDto(
    @SerialName("image_url") val imageUrl: String,
    @SerialName("scramble_data") val scrambleData: String?,
)

@Serializable
class HomeSectionsDto(
    @SerialName("latest_comic_updates") val latestComicUpdates: List<LatestComicUpdateDto> = emptyList(),
)

@Serializable
class LatestComicUpdateDto(
    @SerialName("series_title") private val seriesTitle: String,
    @SerialName("series_slug") private val seriesSlug: String,
    @SerialName("poster_image_url") private val posterImageUrl: String?,
) {
    fun toSManga(mangaUrlPrefix: String, apiUrl: String) = SManga(
        url = "$mangaUrlPrefix$seriesSlug",
        title = seriesTitle.trim(),
        thumbnailUrl = posterImageUrl?.toImageUrl(apiUrl),
    )
}

// The site reader's image url rules: mirror proxy links open their target, uploads load from the current API host
internal fun String.toImageUrl(apiUrl: String): String {
    val api = apiUrl.toHttpUrl()
    val url = api.resolve(this) ?: return this
    if (url.encodedPath.endsWith("/agc-mirror/image-proxy")) return url.queryParameter("url") ?: this
    if (!url.encodedPath.startsWith("/api/uploads/")) return this
    return url.newBuilder().scheme(api.scheme).host(api.host).port(api.port).build().toString()
}

private val bareChapterLabelRegex = """ch\w*\.?\s*[\d.]+""".toRegex(RegexOption.IGNORE_CASE)

private fun String?.parseStatus() = when (this?.lowercase()) {
    "ongoing" -> SManga.Status.ONGOING
    "completed" -> SManga.Status.COMPLETED
    "hiatus" -> SManga.Status.ON_HIATUS
    else -> SManga.Status.UNKNOWN
}

// Some sites send the list as a JSON-encoded string
private fun JsonElement?.toTitles(): List<String> = when {
    this is JsonArray -> parseAs<List<String>>()
    this is JsonPrimitive && isString -> content.parseAs<List<String>>()
    else -> emptyList()
}
