package eu.kanade.tachiyomi.extension.en.comix

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Calendar

const val CHAPTER_ID_MEMO = "chapterId"
const val CHAPTER_VOTES_MEMO = "votes"
const val CHAPTER_OFFICIAL_MEMO = "official"
const val CHAPTER_GROUP_ID_MEMO = "groupId"
const val CHAPTER_LIST_DEDUPLICATED_MEMO = "chapterListDeduplicated"
const val CHAPTER_LIST_BLOCKED_GROUPS_MEMO = "chapterListBlacklist"
const val CHAPTER_LIST_GROUP_ORDER_MEMO = "chapterListGroupOrder"
const val CHAPTER_DATA_VERSION_MEMO = "chapterDataVersion"

@Serializable
class Term(
    val title: String,
)

@Serializable
class TagSearchResponse(
    val result: List<TagSearchHit>,
)

@Serializable
class TagSearchHit(val id: Int, val label: String)

@Serializable
class Manga(
    private val title: String,
    private val altTitles: List<String> = emptyList(),
    private val synopsis: String?,
    private val type: String = "",
    private val poster: Poster?,
    private val status: String = "",
    private val contentRating: String = "safe",
    private val authors: List<Term>?,
    private val artists: List<Term>?,
    private val genres: List<Term>?,
    private val tags: List<Term>?,
    private val demographics: List<Term>?,
    private val formats: List<Term>?,
    private val publishers: List<Term>?,
    private val ratedAvg: Double = 0.0,
    private val ratedCount: Long = 0L,
    private val followsTotal: Long = 0L,
    private val rank: Int = 0,
    private val year: Int?,
    private val originalLanguage: String?,
    private val links: Map<String, String?>?,
    private val url: String,
) {
    @Serializable
    class Poster(
        private val medium: String?,
        private val large: String?,
    ) {
        fun from(baseUrl: HttpUrl) = (large ?: medium)?.let { baseUrl.resolve(it)?.toString() }
    }

    fun toSManga(baseUrl: HttpUrl) = SManga(
        url = url.substringAfter("/title"),
        title = title,
        author = authors?.joinToString { it.title },
        artist = artists?.joinToString { it.title },
        description = MarkdownDescription.Builder().apply {
            markdown(synopsis)
        }.build(),
        altTitles = this@Manga.altTitles,
        rating = SManga.Rating.of(ratedAvg.takeIf { it > 0 }, max = 10, votes = ratedCount.takeIf { it > 0 }),
        stats = SManga.Stats(followers = followsTotal.takeIf { it > 0 }),
        extraInfo = listOf(
            SManga.ExtraInfo("Year", year?.takeIf { it > 0 }?.toString()),
            SManga.ExtraInfo("Publisher", publishers?.map { it.title }.orEmpty()),
            SManga.ExtraInfo("Content rating", this@Manga.contentRating.replaceFirstChar(Char::uppercase)),
            SManga.ExtraInfo("Rank", rank.takeIf { it > 0 }?.let { "#$it" }),
        ),
        externalLinks = getTrackerLinks().map { (label, url) -> SManga.ExternalLink(label, url) },
        originalLanguage = this@Manga.originalLanguage?.ifEmpty { null },
        initialized = true,
        status = parseStatus(),
        thumbnailUrl = poster?.from(baseUrl),
        genres = getGenres(),
        contentRating = parseContentRating(),
        trackers = SManga.Trackers(
            aniList = trackerId("al"),
            mangaBaka = trackerId("mb"),
            mangaUpdates = trackerId("mu")?.toLongOrNull(36)?.toString(),
            myAnimeList = trackerId("mal"),
        ),
    )

    fun toBasicSManga(baseUrl: HttpUrl) = SManga(
        url = url.substringAfter("/title"),
        title = title,
        status = parseStatus(),
        thumbnailUrl = poster?.from(baseUrl),
    )

    private fun parseStatus() = when (status) {
        "releasing" -> SManga.Status.ONGOING
        "on_hiatus" -> SManga.Status.ON_HIATUS
        "finished" -> SManga.Status.COMPLETED
        "discontinued" -> SManga.Status.CANCELLED
        else -> SManga.Status.UNKNOWN
    }

    private fun parseContentRating() = when (contentRating) {
        "safe" -> SManga.ContentRating.Everyone
        "suggestive" -> SManga.ContentRating.Teen
        "erotica" -> SManga.ContentRating.Mature
        "pornographic" -> SManga.ContentRating.Adults
        else -> null
    }

    private fun trackerId(site: String) = links?.get(site)?.toHttpUrlOrNull()?.pathSegments?.last()

    private fun getTrackerLinks(): List<Pair<String, String?>> {
        val linkMap = links ?: return emptyList()
        val siteNames = mapOf(
            "al" to "AniList",
            "mal" to "MyAnimeList",
            "mu" to "MangaUpdates",
            "md" to "MangaDex",
            "mb" to "MangaBaka",
        )
        val known = siteNames.map { (key, name) -> name to linkMap[key] }
        val unknown = linkMap.filterKeys { it !in siteNames }
            .map { (key, url) -> key.uppercase() to url?.takeIf { it.startsWith("http") } }
        return known + unknown
    }

    private fun getGenres() = buildList {
        when (type) {
            "manhwa" -> add("Manhwa")
            "manhua" -> add("Manhua")
            "manga" -> add("Manga")
            else -> add("Other")
        }
        formats?.map { it.title }?.let { addAll(it) }
        genres?.map { it.title }?.let { addAll(it) }
        demographics?.map { it.title }?.let { addAll(it) }
        tags?.map { it.title }?.let { addAll(it) }
        if (contentRating == "erotica" || contentRating == "pornographic") add("NSFW")
    }.distinct()
}

@Serializable
class ApiResponse<T>(val result: T)

@Serializable
class Meta(
    val page: Int,
    val lastPage: Int,
)

@Serializable
class MangaItems(
    val items: List<Manga>,
    val meta: Meta,
)

@Serializable
class ChapterItems(
    val items: List<Chapter>,
    val meta: Meta,
)

@Serializable
class ApiRefusal(
    val code: JsonPrimitive?,
    val error: String?,
)

@Serializable
class Chapter(
    val id: Int,
    private val url: String,
    private val number: Double,
    private val volume: Int = 0,
    private val name: String?,
    private val votes: Int = 0,
    private val createdAtFormatted: String = "",
    private val group: Uploader?,
    private val creator: Uploader?,
    private val isOfficial: Boolean = false,
) {
    @Serializable
    class Uploader(
        val id: Int?,
        val name: String?,
    )

    fun toSChapter() = SChapter(
        url = url.removePrefix("/"),
        name = buildString {
            if (volume > 0) append("Vol. $volume ")
            append("Chapter ")
            append(number.toString().removeSuffix(".0"))
            name?.takeUnless { it.isEmpty() }?.let { append(": $it") }
        },
        volume = volume.takeIf { it > 0 },
        number = number,
        scanlators = listOf(group?.name ?: creator?.name ?: if (isOfficial) "Official" else "Unknown"),
        dateUpload = parseRelativeDate(createdAtFormatted),
        memo = buildJsonObject {
            put(CHAPTER_ID_MEMO, id)
            put(CHAPTER_VOTES_MEMO, votes)
            put(CHAPTER_OFFICIAL_MEMO, isOfficial)
            group?.id?.let { put(CHAPTER_GROUP_ID_MEMO, it) }
        },
    )
}

@Serializable
class ChapterPagesResult(val pages: ChapterPages)

@Serializable
class ChapterPages(
    val items: List<PageDto>,
    private val alt: List<String> = emptyList(),
    private val alt2: JsonPrimitive?,
    @SerialName("alt_node") private val altNode: JsonPrimitive?,
) {
    fun altHosts(host: String, index: Int): List<String> {
        val label = host.substringBefore('.')
        val domain = host.substringAfter('.')
        val domains = listOfNotNull(domain, alt.getOrNull(index % alt.size.coerceAtLeast(1)), alt2?.content).distinct()
        val labels = listOfNotNull(label, altNode?.content).distinct()
        return labels.flatMap { l -> domains.map { "$l.$it" } } - host
    }

    @Serializable
    class PageDto(val url: String)
}

private val DATE_REGEX = Regex("""^(\d+)\s*(s|m|h|d|w|mo|mos|y|yr|yrs|min|mins|sec|secs|hr|hrs|day|days|week|weeks|month|months|year|years)$""")

fun parseRelativeDate(dateStr: String): Long {
    if (dateStr.isEmpty()) return 0L
    val trimmed = dateStr.trim().lowercase().removeSuffix(" ago")
    val match = DATE_REGEX.find(trimmed) ?: return 0L

    val amount = match.groupValues[1].toIntOrNull() ?: return 0L
    val unit = match.groupValues[2]

    val calendar = Calendar.getInstance()
    when (unit) {
        "s", "sec", "secs" -> calendar.add(Calendar.SECOND, -amount)
        "m", "min", "mins" -> calendar.add(Calendar.MINUTE, -amount)
        "h", "hr", "hrs" -> calendar.add(Calendar.HOUR_OF_DAY, -amount)
        "d", "day", "days" -> calendar.add(Calendar.DAY_OF_YEAR, -amount)
        "w", "week", "weeks" -> calendar.add(Calendar.WEEK_OF_YEAR, -amount)
        "mo", "mos", "month", "months" -> calendar.add(Calendar.MONTH, -amount)
        "y", "yr", "yrs", "year", "years" -> calendar.add(Calendar.YEAR, -amount)
    }
    return calendar.timeInMillis
}

@Serializable
class WafVerifyRequest(
    @SerialName("cf_turnstile_token") private val cfTurnstileToken: String,
)

@Serializable
class WafVerifyResponse(val success: Boolean)
