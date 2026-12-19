package eu.kanade.tachiyomi.extension.en.oriyami

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class PagedList(
    val results: List<MangaItem>,
    @SerialName("has_next") val hasNext: Boolean,
)

@Serializable
class BrowseList(
    val results: List<MangaItem>,
    val next: String? = null,
)

@Serializable
class MangaItem(
    private val title: String,
    private val slug: String,
    private val type: String,
    @SerialName("cover_url") private val coverUrl: String?,
    private val status: String?,
    private val genres: List<String>? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@MangaItem.title
        thumbnailUrl = coverUrl
        this@MangaItem.genres?.let { genres = (listOf(type) + it).distinct() }
        status = parseStatus(this@MangaItem.status)
        memo = buildJsonObject { put(MEMO_TYPE, type) }
    }
}

@Serializable
class MangaDetails(
    private val title: String,
    val slug: String,
    val type: String,
    private val mangakas: List<String>,
    @SerialName("alternative_names") private val alternativeNames: List<String>,
    private val synopsis: String?,
    @SerialName("cover_url") private val coverUrl: String?,
    private val genres: List<String>,
    private val status: String?,
    private val demographic: String?,
    @SerialName("release_year") private val releaseYear: Int?,
    @SerialName("has_anime_adaptation") private val hasAnimeAdaptation: Boolean,
    @SerialName("avg_rating") private val avgRating: Double,
    @SerialName("rating_count") private val ratingCount: Int,
    private val sources: List<TrackerLink>,
    val scans: List<Scan>,
    @SerialName("relations_outgoing") val relations: List<MangaItem>,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@MangaDetails.title
        author = mangakas.joinToString().ifEmpty { null }
        thumbnailUrl = coverUrl
        genres = (listOfNotNull(type, demographic) + this@MangaDetails.genres).distinct()
        originalLanguage = when (type.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        status = parseStatus(this@MangaDetails.status)
        description = buildString {
            if (hasAnimeAdaptation) append("Has anime", "\n\n")
            synopsis?.let { append(it.trim()) }
        }.trim().ifEmpty { null }
        rating = if (ratingCount > 0) SManga.Rating.of(avgRating, max = 5, votes = ratingCount) else null
        extraInfo = listOf(SManga.ExtraInfo("Year", releaseYear?.toString()))
        altTitles = alternativeNames.map { name -> name.replace(WHITESPACE_REGEX, " ").trim().capitalizeWords() }
        externalLinks = sources.map { SManga.ExternalLink(it.label, it.url) }
        memo = buildJsonObject { put(MEMO_TYPE, type) }
    }
}

@Serializable
class TrackerLink(
    @SerialName("site_label") val label: String,
    val url: String,
)

@Serializable
class Scan(
    private val number: String,
    private val kind: String,
    @SerialName("created_at") private val createdAt: String,
    @SerialName("published_at") private val publishedAt: String?,
) {
    fun toSChapter(slug: String, type: String) = SChapter.create().apply {
        url = "$slug/${kind.lowercase()}-${this@Scan.number}"
        name = "$kind ${this@Scan.number}"
        dateUpload = Instant.tryParse(publishedAt ?: createdAt)
        memo = buildJsonObject {
            put(MEMO_TYPE, type)
            put(MEMO_SLUG, slug)
            put(MEMO_NUMBER, this@Scan.number)
        }
    }
}

@Serializable
class ChapterPages(val pages: List<PageImage>)

@Serializable
class PageImage(@SerialName("image_url") val imageUrl: String)

@Serializable
class LibraryData(
    val initialMeta: LibraryMeta,
    val initialYears: List<Int>,
)

@Serializable
class LibraryMeta(
    val types: List<String>,
    val statuses: List<String>,
    val demographics: List<String>,
    val genres: List<String>,
)

private val WHITESPACE_REGEX = Regex("""\s+""")

// the site capitalises each word of the alternative names it shows
private fun String.capitalizeWords() = mapIndexed { i, char ->
    if (char.isLowerCase() && (i == 0 || !this[i - 1].isWordPart())) char.titlecaseChar() else char
}.joinToString("")

private fun Char.isWordPart() = isLetterOrDigit() || this in "'’" || category == CharCategory.NON_SPACING_MARK

private fun parseStatus(status: String?) = when (status) {
    "Ongoing" -> SManga.Status.ONGOING
    "Completed" -> SManga.Status.COMPLETED
    "Hiatus" -> SManga.Status.ON_HIATUS
    "Cancelled" -> SManga.Status.CANCELLED
    else -> SManga.Status.UNKNOWN
}

const val MEMO_TYPE = "type"
const val MEMO_SLUG = "slug"
const val MEMO_NUMBER = "number"
